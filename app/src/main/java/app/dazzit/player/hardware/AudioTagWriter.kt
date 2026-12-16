package app.dazzit.player.hardware

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class TagWriteResult(
    val succeeded: Boolean,
    val writtenSidecarUri: String? = null,
    val writtenEmbedded: Boolean = false,
    val recoverableIntent: IntentSender? = null,
    val message: String,
)

/**
 * Pure Kotlin audio container tag writer & LRC sidecar writer.
 * Supports:
 * - Separate `.lrc` sidecar writing beside local files (`file://`), writable SAF trees, or app Lyrics folder.
 * - Embedded tag patching for ID3v2 (MP3), FLAC (`VORBIS_COMMENT` + `PICTURE`), and WAV (`id3 ` RIFF chunk).
 */
object AudioTagWriter {

    suspend fun writeLrcSidecar(
        context: Context,
        audioUri: Uri,
        lrcText: String,
    ): TagWriteResult = withContext(Dispatchers.IO) {
        if (lrcText.isBlank()) {
            return@withContext TagWriteResult(succeeded = false, message = "Lyrics text empty")
        }
        val lrcBytes = lrcText.toByteArray(Charsets.UTF_8)

        // 1. Direct file:// sibling .lrc
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            val audioFile = audioUri.path?.let { File(it) }
            val parent = audioFile?.parentFile
            if (audioFile != null && parent != null && parent.canWrite()) {
                val baseName = audioFile.nameWithoutExtension.ifBlank { "lyrics" }
                val lrcFile = File(parent, "$baseName.lrc")
                return@withContext try {
                    lrcFile.writeBytes(lrcBytes)
                    TagWriteResult(
                        succeeded = true,
                        writtenSidecarUri = Uri.fromFile(lrcFile).toString(),
                        message = "Saved ${lrcFile.name}",
                    )
                } catch (e: Exception) {
                    writeLrcAppFallback(context, baseName, lrcBytes)
                }
            }
        }

        // 2. SAF DocumentUri sibling if backed by persisted tree
        val displayName = queryDisplayName(context, audioUri)
        val baseName = displayName.substringBeforeLast('.', displayName).ifBlank { "lyrics" }
        val targetName = "$baseName.lrc"

        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            val docId = runCatching { DocumentsContract.getDocumentId(audioUri) }.getOrNull()
            val slashIdx = docId?.lastIndexOf('/') ?: -1
            if (docId != null && slashIdx > 0) {
                val folderDocId = docId.substring(0, slashIdx)
                val parentUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(audioUri, folderDocId)
                }.getOrNull()
                if (parentUri != null) {
                    val existingSib = runCatching {
                        DocumentsContract.buildDocumentUriUsingTree(audioUri, "$folderDocId/$targetName")
                    }.getOrNull()
                    val writtenUri = if (existingSib != null && canOpenWrite(context, existingSib)) {
                        runCatching {
                            context.contentResolver.openOutputStream(existingSib, "wt")?.use { it.write(lrcBytes) }
                            existingSib
                        }.getOrNull()
                    } else {
                        runCatching {
                            val created = DocumentsContract.createDocument(
                                context.contentResolver,
                                parentUri,
                                "application/octet-stream",
                                targetName,
                            )
                            if (created != null) {
                                context.contentResolver.openOutputStream(created, "wt")?.use { it.write(lrcBytes) }
                            }
                            created
                        }.getOrNull()
                    }
                    if (writtenUri != null) {
                        return@withContext TagWriteResult(
                            succeeded = true,
                            writtenSidecarUri = writtenUri.toString(),
                            message = "Saved $targetName beside track",
                        )
                    }
                }
            }
        }

        // 3. Fallback to app-specific external Lyrics directory + customLrcUris binding
        writeLrcAppFallback(context, baseName, lrcBytes)
    }

    private fun writeLrcAppFallback(
        context: Context,
        baseName: String,
        lrcBytes: ByteArray,
    ): TagWriteResult {
        val dir = context.getExternalFilesDir("Lyrics") ?: File(context.filesDir, "lyrics_sidecars")
        if (!dir.exists()) dir.mkdirs()
        val safeName = baseName.replace(Regex("""[\\/:*?"<>|]"""), "_").take(80).ifBlank { "lyrics" }
        val outFile = File(dir, "$safeName.lrc")
        return try {
            outFile.writeBytes(lrcBytes)
            TagWriteResult(
                succeeded = true,
                writtenSidecarUri = Uri.fromFile(outFile).toString(),
                message = "Saved ${outFile.name} in app Lyrics folder",
            )
        } catch (e: Exception) {
            TagWriteResult(succeeded = false, message = e.message ?: "Failed saving LRC")
        }
    }

    suspend fun writeEmbeddedAttributes(
        context: Context,
        audioUri: Uri,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        coverBytes: ByteArray? = null,
        lyricsText: String? = null,
    ): TagWriteResult = withContext(Dispatchers.IO) {
        if (title == null && artist == null && album == null && coverBytes == null && lyricsText == null) {
            return@withContext TagWriteResult(succeeded = true, message = "No tag changes requested")
        }

        val tempFile = try {
            File.createTempFile("dazzit_tag_", ".tmp", context.cacheDir)
        } catch (e: Exception) {
            return@withContext TagWriteResult(succeeded = false, message = e.message ?: "Cannot create temp file")
        }

        try {
            val patchedOk = try {
                context.contentResolver.openInputStream(audioUri)?.use { src ->
                    patchAudioStreamToFile(
                        input = BufferedInputStream(src, 64 * 1024),
                        destFile = tempFile,
                        title = title,
                        artist = artist,
                        album = album,
                        coverBytes = coverBytes,
                        lyricsText = lyricsText,
                    )
                }
            } catch (e: Exception) {
                return@withContext TagWriteResult(succeeded = false, message = e.message ?: "Cannot read audio file")
            } ?: return@withContext TagWriteResult(succeeded = false, message = "Empty audio stream")

            if (!patchedOk || tempFile.length() == 0L) {
                return@withContext TagWriteResult(
                    succeeded = false,
                    writtenEmbedded = false,
                    message = "Container does not support inline patching; saved in app library index",
                )
            }

            return@withContext try {
                if (audioUri.scheme.equals("file", ignoreCase = true)) {
                    val path = audioUri.path ?: return@withContext TagWriteResult(succeeded = false, message = "Invalid file path")
                    val target = File(path)
                    val siblingTmp = target.parentFile?.let { parent ->
                        runCatching { File.createTempFile(".dazzit_swap_", ".tmp", parent) }.getOrNull()
                    }
                    if (siblingTmp != null) {
                        try {
                            copyFile(tempFile, siblingTmp)
                            if (!siblingTmp.renameTo(target)) {
                                copyFile(tempFile, target)
                            }
                        } finally {
                            siblingTmp.delete()
                        }
                    } else {
                        copyFile(tempFile, target)
                    }
                    TagWriteResult(succeeded = true, writtenEmbedded = true, message = "Updated embedded audio tags")
                } else {
                    val out = context.contentResolver.openOutputStream(audioUri, "wt")
                    if (out == null) {
                        TagWriteResult(succeeded = false, message = "Read-only URI; applied in library index")
                    } else {
                        out.use { dst ->
                            FileInputStream(tempFile).use { src ->
                                copyStream(src, dst)
                            }
                        }
                        TagWriteResult(succeeded = true, writtenEmbedded = true, message = "Updated embedded audio tags")
                    }
                }
            } catch (sec: SecurityException) {
                var intentSender: IntentSender? = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    intentSender = runCatching {
                        MediaStore.createWriteRequest(context.contentResolver, listOf(audioUri)).intentSender
                    }.getOrNull()
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                    intentSender = sec.userAction.actionIntent.intentSender
                }
                TagWriteResult(
                    succeeded = false,
                    recoverableIntent = intentSender,
                    message = "Write permission required for file; applied in library index",
                )
            } catch (e: Exception) {
                TagWriteResult(
                    succeeded = false,
                    message = e.message ?: "File write blocked; applied in library index",
                )
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun patchAudioStreamToFile(
        input: InputStream,
        destFile: File,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): Boolean {
        val head = readAtMost(input, 12)
        if (head.size < 12) return false

        // 1. FLAC (`fLaC`)
        if (head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
            head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte()
        ) {
            return patchFlacStreamToFile(head, input, destFile, title, artist, album, coverBytes, lyricsText)
        }

        // 2. WAV (`RIFF....WAVE`)
        if (head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'A'.code.toByte() &&
            head[10] == 'V'.code.toByte() && head[11] == 'E'.code.toByte()
        ) {
            return patchWavStreamToFile(input, destFile, title, artist, album, coverBytes, lyricsText)
        }

        // 3. MP3 (`ID3` or raw MPEG frame sync)
        val hasId3 = head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()
        val hasMpegSync = (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0
        if (hasId3 || hasMpegSync) {
            return patchMp3StreamToFile(head, hasId3, input, destFile, title, artist, album, coverBytes, lyricsText)
        }

        return false
    }

    private fun patchFlacStreamToFile(
        head12: ByteArray,
        input: InputStream,
        destFile: File,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): Boolean {
        val prefixReader = java.io.SequenceInputStream(
            java.io.ByteArrayInputStream(head12, 4, head12.size - 4),
            input,
        )
        var streamInfoBlock: Pair<Int, ByteArray>? = null
        val otherBlocks = mutableListOf<Pair<Int, ByteArray>>()
        var existingComments = linkedMapOf<String, MutableList<String>>()
        var vendor = "Dazz It!"
        var existingPictureData: ByteArray? = null

        var isLast = false
        val blockHdr = ByteArray(4)
        while (!isLast) {
            if (!readFullyOrFalse(prefixReader, blockHdr)) return false
            val header = blockHdr[0].toInt() and 0xFF
            isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val len = ((blockHdr[1].toInt() and 0xFF) shl 16) or
                ((blockHdr[2].toInt() and 0xFF) shl 8) or
                (blockHdr[3].toInt() and 0xFF)
            if (len < 0 || len > MAX_METADATA_BLOCK_BYTES) return false
            val payload = ByteArray(len)
            if (len > 0 && !readFullyOrFalse(prefixReader, payload)) return false
            when (blockType) {
                0 -> streamInfoBlock = 0 to payload
                1 -> Unit
                4 -> {
                    val parsed = parseFlacVorbisComments(payload)
                    if (parsed != null) {
                        vendor = parsed.first
                        existingComments = parsed.second
                    }
                }
                6 -> existingPictureData = payload
                else -> otherBlocks += blockType to payload
            }
        }
        val si = streamInfoBlock ?: return false
        val finalBlocks = buildFlacMetadataBlocks(
            streamInfoBlock = si,
            otherBlocks = otherBlocks,
            vendor = vendor,
            existingComments = existingComments,
            existingPictureData = existingPictureData,
            title = title,
            artist = artist,
            album = album,
            coverBytes = coverBytes,
            lyricsText = lyricsText,
        )
        BufferedOutputStream(FileOutputStream(destFile), 64 * 1024).use { out ->
            writeFlacHeaderBlocks(out, finalBlocks)
            copyStream(prefixReader, out)
            out.flush()
        }
        return true
    }

    private fun patchMp3StreamToFile(
        head12: ByteArray,
        hasId3: Boolean,
        input: InputStream,
        destFile: File,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): Boolean {
        val existingFrames: List<Pair<String, ByteArray>>
        val remainderStream: InputStream
        if (hasId3) {
            val tagSize = syncSafeToInt(head12, 6)
            if (tagSize < 0 || tagSize > MAX_METADATA_BLOCK_BYTES) return false
            val major = head12[3].toInt() and 0xFF
            val tagBody = ByteArray(tagSize)
            val preRead = (head12.size - 10).coerceAtMost(tagSize)
            if (preRead > 0) {
                System.arraycopy(head12, 10, tagBody, 0, preRead)
            }
            if (tagSize > preRead) {
                if (!readFullyOrFalse(input, tagBody, preRead, tagSize - preRead)) return false
                remainderStream = input
            } else {
                val extraStart = 10 + tagSize
                remainderStream = if (extraStart < head12.size) {
                    java.io.SequenceInputStream(
                        java.io.ByteArrayInputStream(head12, extraStart, head12.size - extraStart),
                        input,
                    )
                } else {
                    input
                }
            }
            existingFrames = parseId3v2Frames(tagBody, 0, tagBody.size, major, hasTagFlagsByte = head12[5].toInt())
        } else {
            existingFrames = emptyList()
            remainderStream = java.io.SequenceInputStream(
                java.io.ByteArrayInputStream(head12),
                input,
            )
        }

        val tagBytes = buildPatchedId3v23Tag(existingFrames, title, artist, album, coverBytes, lyricsText)
        BufferedOutputStream(FileOutputStream(destFile), 64 * 1024).use { out ->
            out.write(tagBytes)
            copyStream(remainderStream, out)
            out.flush()
        }
        return true
    }

    private fun patchWavStreamToFile(
        input: InputStream,
        destFile: File,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): Boolean {
        var existingId3: ByteArray? = null
        var sawChunk = false
        BufferedOutputStream(FileOutputStream(destFile), 64 * 1024).use { out ->
            out.write("RIFF".toByteArray(Charsets.ISO_8859_1))
            out.write(ByteArray(4))
            out.write("WAVE".toByteArray(Charsets.ISO_8859_1))

            val chunkHdr = ByteArray(8)
            while (true) {
                val read = readAtMost(input, 8)
                if (read.isEmpty()) break
                if (read.size < 8) return false
                System.arraycopy(read, 0, chunkHdr, 0, 8)
                val id = String(chunkHdr, 0, 4, Charsets.ISO_8859_1)
                val unsignedSize = ByteBuffer.wrap(chunkHdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                val sizeLong = unsignedSize.toLong() and 0xFFFFFFFFL
                if (sizeLong > 0x7FFF_FF00L) return false
                sawChunk = true

                if (id.equals("id3 ", ignoreCase = true) || id.equals("ID3 ", ignoreCase = true)) {
                    if (sizeLong <= MAX_METADATA_BLOCK_BYTES) {
                        val buf = ByteArray(sizeLong.toInt())
                        if (!readFullyOrFalse(input, buf)) return false
                        existingId3 = buf
                    } else {
                        if (!skipExactBytes(input, sizeLong)) return false
                    }
                    if ((sizeLong and 1L) == 1L) input.read()
                } else {
                    out.write(chunkHdr)
                    if (!copyExactBytes(input, out, sizeLong)) return false
                    if ((sizeLong and 1L) == 1L) {
                        val pad = input.read()
                        out.write(if (pad >= 0) pad else 0)
                    }
                }
            }
            if (!sawChunk) return false
            val patchedId3 = patchMp3Id3v2Bytes(
                original = existingId3 ?: ByteArray(0),
                title = title,
                artist = artist,
                album = album,
                coverBytes = coverBytes,
                lyricsText = lyricsText,
            )
            out.write("id3 ".toByteArray(Charsets.ISO_8859_1))
            out.write(intToLittleEndian(patchedId3.size))
            out.write(patchedId3)
            if ((patchedId3.size and 1) == 1) out.write(0)
            out.flush()
        }

        val riffPayloadSize = destFile.length() - 8L
        if (riffPayloadSize <= 4L || riffPayloadSize > 0xFFFF_FFFFL) return false
        RandomAccessFile(destFile, "rw").use { raf ->
            raf.seek(4L)
            raf.write(intToLittleEndian(riffPayloadSize.toInt()))
        }
        return true
    }

    /**
     * Pure container-aware audio byte patcher (also unit-tested directly without Context):
     * - FLAC (`fLaC`)
     * - WAV (`RIFF....WAVE`)
     * - MP3 / ID3 (`ID3` header or MPEG frame sync `0xFF 0xE*` / `0xFF 0xF*`)
     */
    fun patchAudioBytesByHeader(
        original: ByteArray,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        coverBytes: ByteArray? = null,
        lyricsText: String? = null,
    ): ByteArray? {
        if (original.size < 12) return null

        // 1. FLAC
        if (original[0] == 'f'.code.toByte() && original[1] == 'L'.code.toByte() &&
            original[2] == 'a'.code.toByte() && original[3] == 'C'.code.toByte()
        ) {
            return patchFlacBytes(original, title, artist, album, coverBytes, lyricsText)
        }

        // 2. WAV RIFF
        if (original[0] == 'R'.code.toByte() && original[1] == 'I'.code.toByte() &&
            original[2] == 'F'.code.toByte() && original[3] == 'F'.code.toByte() &&
            original[8] == 'W'.code.toByte() && original[9] == 'A'.code.toByte() &&
            original[10] == 'V'.code.toByte() && original[11] == 'E'.code.toByte()
        ) {
            return patchWavRiffBytes(original, title, artist, album, coverBytes, lyricsText)
        }

        // 3. ID3v2 / MP3 MPEG frame
        val hasId3 = original[0] == 'I'.code.toByte() && original[1] == 'D'.code.toByte() && original[2] == '3'.code.toByte()
        val hasMpegSync = (original[0].toInt() and 0xFF) == 0xFF && (original[1].toInt() and 0xE0) == 0xE0
        if (hasId3 || hasMpegSync) {
            return patchMp3Id3v2Bytes(original, title, artist, album, coverBytes, lyricsText)
        }

        return null
    }

    // ---- ID3v2.3 Patcher (MP3 & WAV id3 chunk) ----

    private fun patchMp3Id3v2Bytes(
        original: ByteArray,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): ByteArray {
        val (existingFrames, audioStartOffset) = if (
            original.size >= 10 &&
            original[0] == 'I'.code.toByte() && original[1] == 'D'.code.toByte() && original[2] == '3'.code.toByte()
        ) {
            val tagSize = syncSafeToInt(original, 6)
            val totalHeader = (10 + tagSize).coerceAtMost(original.size)
            val major = original[3].toInt() and 0xFF
            val parsed = parseId3v2Frames(
                data = original,
                start = 10,
                end = totalHeader,
                majorVersion = major,
                hasTagFlagsByte = original[5].toInt(),
            )
            parsed to totalHeader
        } else {
            emptyList<Pair<String, ByteArray>>() to 0
        }

        val tagBytes = buildPatchedId3v23Tag(existingFrames, title, artist, album, coverBytes, lyricsText)
        val out = ByteArrayOutputStream(tagBytes.size + (original.size - audioStartOffset))
        out.write(tagBytes)
        out.write(original, audioStartOffset, original.size - audioStartOffset)
        return out.toByteArray()
    }

    private fun buildPatchedId3v23Tag(
        existingFrames: List<Pair<String, ByteArray>>,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): ByteArray {
        val replaceIds = buildSet {
            if (title != null) add("TIT2")
            if (artist != null) add("TPE1")
            if (album != null) add("TALB")
            if (coverBytes != null) add("APIC")
            if (lyricsText != null) add("USLT")
        }

        val kept = existingFrames.filterNot { (id, _) -> id in replaceIds }
        val newFrames = mutableListOf<Pair<String, ByteArray>>()
        if (title != null) newFrames += "TIT2" to encodeId3TextPayload(title)
        if (artist != null) newFrames += "TPE1" to encodeId3TextPayload(artist)
        if (album != null) newFrames += "TALB" to encodeId3TextPayload(album)
        if (lyricsText != null) newFrames += "USLT" to encodeId3UsltPayload(lyricsText)
        if (coverBytes != null) newFrames += "APIC" to encodeId3ApicPayload(coverBytes)
        return buildId3v23Tag(kept + newFrames)
    }

    private fun parseId3v2Frames(
        data: ByteArray,
        start: Int,
        end: Int,
        majorVersion: Int,
        hasTagFlagsByte: Int = 0,
    ): List<Pair<String, ByteArray>> {
        if (majorVersion !in 3..4) return emptyList()
        val frames = mutableListOf<Pair<String, ByteArray>>()
        var pos = start
        // Skip optional extended header
        if ((hasTagFlagsByte and 0x40) != 0 && pos + 4 <= end) {
            val extSize = if (majorVersion == 4) syncSafeToInt(data, pos) else bigEndianInt(data, pos)
            val skip = if (majorVersion == 4) extSize.coerceAtLeast(4) else (4 + extSize).coerceAtLeast(4)
            pos += skip
        }
        while (pos + 10 <= end) {
            val b0 = data[pos].toInt() and 0xFF
            if (b0 == 0) break // padding
            val id = String(data, pos, 4, Charsets.ISO_8859_1)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) break
            val frameSize = if (majorVersion == 4) syncSafeToInt(data, pos + 4) else bigEndianInt(data, pos + 4)
            val flags2 = data[pos + 9].toInt() and 0xFF
            if (frameSize <= 0 || pos + 10 + frameSize > end) break
            var payloadStart = pos + 10
            var payloadEnd = pos + 10 + frameSize
            pos = payloadEnd

            // Skip compressed/encrypted/unsynchronised frames we cannot safely re-emit raw into v2.3
            if (majorVersion == 4 && (flags2 and 0x0E) != 0) continue
            if (majorVersion == 3 && (flags2 and 0xC0) != 0) continue
            // Strip v2.4 Data Length Indicator (4-byte syncsafe integer) when present
            if (majorVersion == 4 && (flags2 and 0x01) != 0) {
                if (payloadEnd - payloadStart < 4) continue
                payloadStart += 4
            }
            var payload = data.copyOfRange(payloadStart, payloadEnd)
            // Normalize ID3v2.4 UTF-8 (0x03) text frames to UTF-16LE (0x01 + BOM) for ID3v2.3
            if (majorVersion == 4 && id.startsWith("T") && id != "TXXX" && payload.isNotEmpty() && payload[0] == 0x03.toByte()) {
                val utf8Text = String(payload, 1, payload.size - 1, Charsets.UTF_8).trimEnd('\u0000')
                payload = encodeId3TextPayload(utf8Text)
            }
            frames += id to payload
        }
        return frames
    }

    private fun buildId3v23Tag(frames: List<Pair<String, ByteArray>>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, payload) in frames) {
            val fixedId = id.padEnd(4, ' ').take(4).toByteArray(Charsets.ISO_8859_1)
            body.write(fixedId)
            body.write(intToBigEndian(payload.size))
            body.write(0)
            body.write(0)
            body.write(payload)
        }
        // Small 64-byte zero padding
        body.write(ByteArray(64))
        val bodyBytes = body.toByteArray()
        val header = ByteArray(10)
        header[0] = 'I'.code.toByte()
        header[1] = 'D'.code.toByte()
        header[2] = '3'.code.toByte()
        header[3] = 3 // v2.3
        header[4] = 0
        header[5] = 0
        writeSyncSafeInt(header, 6, bodyBytes.size)
        return header + bodyBytes
    }

    private fun encodeId3TextPayload(text: String): ByteArray {
        // UTF-8 encoding byte (0x03) works broadly with UTF-8 parsers and is safe if upgraded or read cleanly,
        // wait: strict ID3v2.3 uses UTF-16 (0x01 + BOM FE FF) for universal MediaMetadataRetriever compatibility!
        val utf16 = text.toByteArray(Charsets.UTF_16LE)
        val out = ByteArrayOutputStream(3 + utf16.size)
        out.write(0x01)
        out.write(0xFF)
        out.write(0xFE)
        out.write(utf16)
        return out.toByteArray()
    }

    private fun encodeId3UsltPayload(text: String): ByteArray {
        // Encoding (0x01 UTF-16LE with BOM), lang "eng", empty desc (0x00, 0x00), lyrics body
        val utf16 = text.toByteArray(Charsets.UTF_16LE)
        val out = ByteArrayOutputStream(8 + utf16.size)
        out.write(0x01)
        out.write('e'.code)
        out.write('n'.code)
        out.write('g'.code)
        out.write(0xFF)
        out.write(0xFE)
        out.write(0x00)
        out.write(0x00)
        out.write(0xFF)
        out.write(0xFE)
        out.write(utf16)
        return out.toByteArray()
    }

    private fun encodeId3ApicPayload(imageBytes: ByteArray): ByteArray {
        val mime = detectImageMime(imageBytes).toByteArray(Charsets.ISO_8859_1)
        val out = ByteArrayOutputStream(4 + mime.size + imageBytes.size)
        out.write(0x00) // ISO-8859-1 description
        out.write(mime)
        out.write(0x00) // null terminator after MIME
        out.write(0x03) // Cover (front)
        out.write(0x00) // empty description null terminator
        out.write(imageBytes)
        return out.toByteArray()
    }

    // ---- FLAC Patcher ----

    private fun patchFlacBytes(
        original: ByteArray,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): ByteArray? {
        var pos = 4
        var streamInfoBlock: Pair<Int, ByteArray>? = null
        val otherBlocks = mutableListOf<Pair<Int, ByteArray>>()
        var existingComments = linkedMapOf<String, MutableList<String>>()
        var vendor = "Dazz It!"
        var existingPictureData: ByteArray? = null

        var isLast = false
        while (!isLast && pos + 4 <= original.size) {
            val header = original[pos].toInt() and 0xFF
            isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val len = ((original[pos + 1].toInt() and 0xFF) shl 16) or
                ((original[pos + 2].toInt() and 0xFF) shl 8) or
                (original[pos + 3].toInt() and 0xFF)
            pos += 4
            if (pos + len > original.size) return null
            val payload = original.copyOfRange(pos, pos + len)
            pos += len

            when (blockType) {
                0 -> streamInfoBlock = 0 to payload
                1 -> { /* drop old padding, we write clean padding */ }
                4 -> {
                    val parsed = parseFlacVorbisComments(payload)
                    if (parsed != null) {
                        vendor = parsed.first
                        existingComments = parsed.second
                    }
                }
                6 -> existingPictureData = payload
                else -> otherBlocks += blockType to payload
            }
        }
        val audioFramesStart = pos
        val si = streamInfoBlock ?: return null
        val finalBlocks = buildFlacMetadataBlocks(
            streamInfoBlock = si,
            otherBlocks = otherBlocks,
            vendor = vendor,
            existingComments = existingComments,
            existingPictureData = existingPictureData,
            title = title,
            artist = artist,
            album = album,
            coverBytes = coverBytes,
            lyricsText = lyricsText,
        )

        val out = ByteArrayOutputStream(original.size + 4096)
        writeFlacHeaderBlocks(out, finalBlocks)
        out.write(original, audioFramesStart, original.size - audioFramesStart)
        return out.toByteArray()
    }

    private fun buildFlacMetadataBlocks(
        streamInfoBlock: Pair<Int, ByteArray>,
        otherBlocks: List<Pair<Int, ByteArray>>,
        vendor: String,
        existingComments: LinkedHashMap<String, MutableList<String>>,
        existingPictureData: ByteArray?,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): List<Pair<Int, ByteArray>> {
        fun removeComment(key: String) {
            val toRemove = existingComments.keys.filter { it.equals(key, ignoreCase = true) }
            toRemove.forEach { existingComments.remove(it) }
        }
        fun setComment(key: String, value: String) {
            val keyUpper = key.uppercase()
            removeComment(keyUpper)
            existingComments[keyUpper] = mutableListOf(value)
        }

        if (title != null) setComment("TITLE", title)
        if (artist != null) setComment("ARTIST", artist)
        if (album != null) setComment("ALBUM", album)
        if (lyricsText != null) {
            removeComment("LYRICS")
            removeComment("SYNCEDLYRICS")
            removeComment("UNSYNCEDLYRICS")
            val isSynced = Regex("""\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\]""").containsMatchIn(lyricsText)
            setComment(if (isSynced) "SYNCEDLYRICS" else "LYRICS", lyricsText)
        }

        val vcPayload = encodeFlacVorbisComments(vendor, existingComments)
        val picPayload = if (coverBytes != null) encodeFlacPictureBlock(coverBytes) else existingPictureData

        val finalBlocks = mutableListOf<Pair<Int, ByteArray>>()
        finalBlocks += streamInfoBlock
        finalBlocks += otherBlocks
        finalBlocks += 4 to vcPayload
        if (picPayload != null) {
            finalBlocks += 6 to picPayload
        }
        finalBlocks += 1 to ByteArray(256)
        return finalBlocks
    }

    private fun writeFlacHeaderBlocks(
        out: OutputStream,
        finalBlocks: List<Pair<Int, ByteArray>>,
    ) {
        out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
        finalBlocks.forEachIndexed { idx, (type, payload) ->
            val lastFlag = if (idx == finalBlocks.lastIndex) 0x80 else 0x00
            out.write(lastFlag or (type and 0x7F))
            out.write((payload.size shr 16) and 0xFF)
            out.write((payload.size shr 8) and 0xFF)
            out.write(payload.size and 0xFF)
            out.write(payload)
        }
    }

    private fun parseFlacVorbisComments(data: ByteArray): Pair<String, LinkedHashMap<String, MutableList<String>>>? {
        if (data.size < 8) return null
        var off = 0
        val vendorLen = ByteBuffer.wrap(data, off, 4).order(ByteOrder.LITTLE_ENDIAN).int
        off += 4
        if (vendorLen < 0 || off + vendorLen + 4 > data.size) return null
        val vendor = String(data, off, vendorLen, Charsets.UTF_8)
        off += vendorLen
        val count = ByteBuffer.wrap(data, off, 4).order(ByteOrder.LITTLE_ENDIAN).int
        off += 4
        val map = linkedMapOf<String, MutableList<String>>()
        for (i in 0 until count.coerceIn(0, 1024)) {
            if (off + 4 > data.size) break
            val itemLen = ByteBuffer.wrap(data, off, 4).order(ByteOrder.LITTLE_ENDIAN).int
            off += 4
            if (itemLen < 0 || off + itemLen > data.size) break
            val entry = String(data, off, itemLen, Charsets.UTF_8)
            off += itemLen
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val k = entry.substring(0, eq).uppercase()
                val v = entry.substring(eq + 1)
                map.getOrPut(k) { mutableListOf() }.add(v)
            }
        }
        return vendor to map
    }

    private fun encodeFlacVorbisComments(
        vendor: String,
        comments: Map<String, List<String>>,
    ): ByteArray {
        val flat = comments.entries.flatMap { (k, vs) -> vs.map { v -> "$k=$v" } }
        val out = ByteArrayOutputStream()
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        out.write(intToLittleEndian(vendorBytes.size))
        out.write(vendorBytes)
        out.write(intToLittleEndian(flat.size))
        for (item in flat) {
            val b = item.toByteArray(Charsets.UTF_8)
            out.write(intToLittleEndian(b.size))
            out.write(b)
        }
        return out.toByteArray()
    }

    private fun encodeFlacPictureBlock(imageBytes: ByteArray): ByteArray {
        val mime = detectImageMime(imageBytes).toByteArray(Charsets.ISO_8859_1)
        val out = ByteArrayOutputStream(32 + mime.size + imageBytes.size)
        out.write(intToBigEndian(3)) // Picture type 3: Front Cover
        out.write(intToBigEndian(mime.size))
        out.write(mime)
        out.write(intToBigEndian(0)) // Description length
        out.write(intToBigEndian(0)) // Width
        out.write(intToBigEndian(0)) // Height
        out.write(intToBigEndian(24)) // Color depth
        out.write(intToBigEndian(0)) // Indexed colors
        out.write(intToBigEndian(imageBytes.size))
        out.write(imageBytes)
        return out.toByteArray()
    }

    // ---- WAV RIFF `id3 ` Chunk Patcher ----

    private fun patchWavRiffBytes(
        original: ByteArray,
        title: String?,
        artist: String?,
        album: String?,
        coverBytes: ByteArray?,
        lyricsText: String?,
    ): ByteArray? {
        var pos = 12
        var existingId3: ByteArray? = null
        val chunks = mutableListOf<Pair<String, ByteArray>>()
        while (pos + 8 <= original.size) {
            val id = String(original, pos, 4, Charsets.ISO_8859_1)
            val size = ByteBuffer.wrap(original, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            pos += 8
            if (size < 0 || pos + size > original.size) break
            val payload = original.copyOfRange(pos, pos + size)
            pos += size + (size and 1)
            if (id.equals("id3 ", ignoreCase = true) || id.equals("ID3 ", ignoreCase = true)) {
                existingId3 = payload
            } else {
                chunks += id to payload
            }
        }
        if (chunks.isEmpty()) return null

        val patchedId3 = patchMp3Id3v2Bytes(
            original = existingId3 ?: ByteArray(0),
            title = title,
            artist = artist,
            album = album,
            coverBytes = coverBytes,
            lyricsText = lyricsText,
        )

        val body = ByteArrayOutputStream(original.size + patchedId3.size + 16)
        body.write("WAVE".toByteArray(Charsets.ISO_8859_1))
        for ((id, payload) in chunks) {
            body.write(id.toByteArray(Charsets.ISO_8859_1))
            body.write(intToLittleEndian(payload.size))
            body.write(payload)
            if ((payload.size and 1) == 1) body.write(0)
        }
        body.write("id3 ".toByteArray(Charsets.ISO_8859_1))
        body.write(intToLittleEndian(patchedId3.size))
        body.write(patchedId3)
        if ((patchedId3.size and 1) == 1) body.write(0)

        val bodyBytes = body.toByteArray()
        val header = ByteArray(8)
        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        val riffSize = intToLittleEndian(bodyBytes.size)
        System.arraycopy(riffSize, 0, header, 4, 4)
        return header + bodyBytes
    }

    private fun detectImageMime(bytes: ByteArray): String {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
        ) {
            return "image/png"
        }
        return "image/jpeg"
    }

    private fun syncSafeToInt(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0x7F) shl 21) or
            ((buf[offset + 1].toInt() and 0x7F) shl 14) or
            ((buf[offset + 2].toInt() and 0x7F) shl 7) or
            (buf[offset + 3].toInt() and 0x7F)
    }

    private fun writeSyncSafeInt(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value shr 21) and 0x7F).toByte()
        buf[offset + 1] = ((value shr 14) and 0x7F).toByte()
        buf[offset + 2] = ((value shr 7) and 0x7F).toByte()
        buf[offset + 3] = (value and 0x7F).toByte()
    }

    private fun bigEndianInt(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)
    }

    private fun intToBigEndian(v: Int): ByteArray = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )

    private fun intToLittleEndian(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 24) and 0xFF).toByte(),
    )

    private fun queryDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return uri.path?.let { File(it).name } ?: "track"
        }
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "track"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "track"
        }
    }

    private fun canOpenWrite(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openFileDescriptor(uri, "w")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun readAtMost(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = input.read(buf, off, count - off)
            if (n < 0) break
            off += n
        }
        return if (off == count) buf else buf.copyOf(off)
    }

    private fun readFullyOrFalse(
        input: InputStream,
        buf: ByteArray,
        offset: Int = 0,
        length: Int = buf.size,
    ): Boolean {
        var off = offset
        val end = offset + length
        while (off < end) {
            val n = input.read(buf, off, end - off)
            if (n < 0) return false
            off += n
        }
        return true
    }

    private fun copyStream(src: InputStream, dst: OutputStream) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = src.read(buf)
            if (n < 0) break
            if (n > 0) dst.write(buf, 0, n)
        }
    }

    private fun copyFile(srcFile: File, dstFile: File) {
        FileInputStream(srcFile).use { src ->
            FileOutputStream(dstFile).use { dst ->
                copyStream(src, dst)
            }
        }
    }

    private fun copyExactBytes(src: InputStream, dst: OutputStream, bytes: Long): Boolean {
        val buf = ByteArray(64 * 1024)
        var remaining = bytes
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = src.read(buf, 0, toRead)
            if (n < 0) return false
            dst.write(buf, 0, n)
            remaining -= n.toLong()
        }
        return true
    }

    private fun skipExactBytes(src: InputStream, bytes: Long): Boolean {
        val buf = ByteArray(16 * 1024)
        var remaining = bytes
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = src.read(buf, 0, toRead)
            if (n < 0) return false
            remaining -= n.toLong()
        }
        return true
    }

    private const val MAX_METADATA_BLOCK_BYTES = 32 * 1024 * 1024
}
