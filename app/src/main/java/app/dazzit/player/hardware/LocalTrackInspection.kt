package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioFormat as AndroidFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.dsd.DsdContainerParser

internal fun inspectLocalTrack(
    context: Context,
    uri: Uri,
    knownDisplayName: String? = null,
    knownMimeType: String? = null,
): LoadedTrackInfo {
    val fileName = knownDisplayName?.takeIf { it.isNotBlank() } ?: queryFileName(context, uri)
    val mime = knownMimeType?.takeIf { it.isNotBlank() } ?: runCatching {
        context.contentResolver.getType(uri)
    }.getOrNull()

    var title = fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Local Track"
    var artist = "Unknown Artist"
    var album = "Local Storage"
    var albumArtist = ""
    var genre: String? = null
    var releaseDate = ""
    var durationMs = 0L
    var bitrateKbps = 0
    var audioDetected = false
    var codec = LocalCodec.fromMimeOrExtension(mime, fileName)
    var sampleRate = 44100
    var channels = 2
    var bitDepth = 16

    if (codec.isDsd()) {
        val dsd = runCatching {
            DsdContainerParser.inspectStream { context.contentResolver.openInputStream(uri) }
        }.getOrNull()
        if (dsd != null) {
            return LoadedTrackInfo(
                uri = uri,
                title = dsd.title?.takeIf { it.isNotBlank() } ?: title,
                artist = dsd.artist?.takeIf { it.isNotBlank() } ?: artist,
                album = dsd.album?.takeIf { it.isNotBlank() } ?: album,
                albumArtist = albumArtist,
                codec = dsd.codec,
                format = dsd.toAudioFormat(),
                durationMs = dsd.durationMs,
                bitrateKbps = dsd.bitrateKbps,
                audioDetected = true,
            )
        }
    }

    // Fast path: parse binary container headers directly in pure Kotlin (avoids MediaMetadataRetriever/MediaExtractor IPC).
    val fastHeader = runCatching {
        AudioHeaderReader.read(
            context = context,
            uri = uri,
            displayNameHint = fileName,
        )
    }.getOrNull()
    if (fastHeader != null && fastHeader.sampleRate > 0 && fastHeader.durationMs > 0L) {
        return LoadedTrackInfo(
            uri = uri,
            title = fastHeader.title?.takeIf { it.isNotBlank() } ?: title,
            artist = fastHeader.artist?.takeIf { it.isNotBlank() } ?: artist,
            album = fastHeader.album?.takeIf { it.isNotBlank() } ?: album,
            albumArtist = fastHeader.albumArtist?.takeIf { it.isNotBlank() } ?: albumArtist,
            codec = fastHeader.codec,
            format = AudioFormat(fastHeader.sampleRate, fastHeader.bitDepth, fastHeader.channels),
            durationMs = fastHeader.durationMs,
            bitrateKbps = fastHeader.bitrateKbps,
            audioDetected = true,
        )
    }

    val lowerExt = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
    val isLosslessHiResCandidate = codec == LocalCodec.FLAC ||
        codec == LocalCodec.WAV ||
        codec == LocalCodec.ALAC ||
        lowerExt == "aif" ||
        lowerExt == "aiff" ||
        lowerExt == "wv"

    // Open underlying ParcelFileDescriptor ONCE and reuse for both MMR and MediaExtractor.
    val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
    if (pfd != null) {
        pfd.use { descriptor ->
            val fd = descriptor.fileDescriptor
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(fd)
                audioDetected = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.takeIf { it.isNotBlank() }?.let { albumArtist = it }
                genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                releaseDate = readReleaseDate(mmr)
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                bitrateKbps = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
            } catch (_: Exception) {
            } finally {
                try {
                    mmr.release()
                } catch (_: Exception) {
                }
            }

            // Skip MediaExtractor completely for lossy formats when MMR already succeeded.
            val needsExtractor = isLosslessHiResCandidate || !audioDetected || durationMs <= 0L
            if (needsExtractor) {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(fd)
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val trackMime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                        if (trackMime.startsWith("audio/")) {
                            audioDetected = true
                            codec = LocalCodec.fromMimeOrExtension(trackMime, fileName)
                            if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (Build.VERSION.SDK_INT >= 30 && fmt.containsKey("bits-per-sample")) {
                                bitDepth = fmt.getInteger("bits-per-sample")
                            } else if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                bitDepth = when (fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                                    AndroidFormat.ENCODING_PCM_FLOAT, AndroidFormat.ENCODING_PCM_32BIT -> 32
                                    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 24
                                    else -> 16
                                }
                            } else if (codec == LocalCodec.FLAC && sampleRate >= 88200) {
                                bitDepth = 24
                            }
                            if (durationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                                durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                            }
                            break
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    extractor.release()
                }
            }
        }
    } else {
        // Fallback for virtual document providers that do not expose a raw FileDescriptor
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            audioDetected = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.takeIf { it.isNotBlank() }?.let { albumArtist = it }
            genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            releaseDate = readReleaseDate(mmr)
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrateKbps = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
        } catch (_: Exception) {
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }
    }

    val finalInfo = LoadedTrackInfo(
        genre = genre,
        releaseDate = releaseDate,
        uri = uri,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        codec = codec,
        format = AudioFormat(sampleRate = sampleRate, bitDepth = bitDepth, channels = channels),
        durationMs = durationMs,
        bitrateKbps = bitrateKbps,
        audioDetected = audioDetected,
    )
    // Fallback header inspection if extension was hidden behind a SAF document provider URI
    if (durationMs <= 0L && bitDepth == 16 && sampleRate == 44100) {
        val probeDsd = runCatching {
            DsdContainerParser.inspectStream { context.contentResolver.openInputStream(uri) }
        }.getOrNull()
        if (probeDsd != null) {
            return finalInfo.copy(
                title = probeDsd.title?.takeIf { it.isNotBlank() } ?: title,
                artist = probeDsd.artist?.takeIf { it.isNotBlank() } ?: artist,
                album = probeDsd.album?.takeIf { it.isNotBlank() } ?: album,
                codec = probeDsd.codec,
                format = probeDsd.toAudioFormat(),
                durationMs = probeDsd.durationMs,
                bitrateKbps = probeDsd.bitrateKbps,
                audioDetected = true,
            )
        }
    }
    return finalInfo
}

private fun queryFileName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        uri.lastPathSegment
    }
}

/** Full tag date when present, else the year. MP4 reports dates as `yyyymmddT…`. */
private fun readReleaseDate(mmr: MediaMetadataRetriever): String {
    val date = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE).orEmpty().trim()
    val compact = Regex("""^(\d{4})(\d{2})(\d{2})""").find(date)?.destructured
    val parsed = compact?.let { (y, m, d) -> "$y-$m-$d" } ?: date.take(10)
    // Android fills unknown MP4 dates with the 1904 container epoch.
    if (app.dazzit.player.core.ReleaseDateSort.parseSortKey(parsed) != null && !parsed.startsWith("1904")) return parsed
    return mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR).orEmpty().trim()
}
