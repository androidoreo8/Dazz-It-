package app.dazzit.player.hardware

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale

data class LyricLine(
    val timeMs: Long?,
    val text: String,
)

data class TrackLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val sourceLabel: String,
)

object LyricsResolver {

    private val TIMESTAMP_REGEX = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private val META_TAG_REGEX = Regex("^\\[(ti|ar|al|au|by|re|ve|length|tool|la):.*]$", RegexOption.IGNORE_CASE)
    private val OFFSET_REGEX = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]$", RegexOption.IGNORE_CASE)

    fun parseLyricsText(rawText: String, sourceLabel: String): TrackLyrics? {
        val cleaned = rawText.replace("\r\n", "\n").replace('\r', '\n').trim('\uFEFF', '\u0000', ' ', '\n')
        if (cleaned.isBlank()) return null

        var offsetMs = 0L
        val timedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<LyricLine>()

        cleaned.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                if (plainLines.isNotEmpty()) plainLines.add(LyricLine(null, ""))
                return@forEach
            }
            val offsetMatch = OFFSET_REGEX.matchEntire(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }
            if (META_TAG_REGEX.matches(trimmed)) return@forEach

            val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val textBody = TIMESTAMP_REGEX.replace(trimmed, "").trim()
                matches.forEach { m ->
                    val mins = m.groupValues[1].toLongOrNull() ?: 0L
                    val secs = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracRaw = m.groupValues[3]
                    val fracMs = when (fracRaw.length) {
                        0 -> 0L
                        1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                        else -> fracRaw.take(3).toLongOrNull() ?: 0L
                    }
                    val totalMs = ((mins * 60L + secs) * 1000L + fracMs - offsetMs).coerceAtLeast(0L)
                    timedLines.add(LyricLine(timeMs = totalMs, text = textBody.ifBlank { "♪" }))
                }
            } else {
                plainLines.add(LyricLine(timeMs = null, text = trimmed))
            }
        }

        return if (timedLines.isNotEmpty()) {
            TrackLyrics(
                lines = timedLines.sortedBy { it.timeMs ?: 0L },
                isSynced = true,
                sourceLabel = sourceLabel,
            )
        } else {
            val trimmedPlain = plainLines.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }
            if (trimmedPlain.isEmpty()) null
            else TrackLyrics(
                lines = trimmedPlain,
                isSynced = false,
                sourceLabel = sourceLabel,
            )
        }
    }

    fun activeLineIndex(lyrics: TrackLyrics?, positionMs: Long): Int {
        if (lyrics == null || !lyrics.isSynced || lyrics.lines.isEmpty()) return -1
        var active = -1
        for (i in lyrics.lines.indices) {
            val ts = lyrics.lines[i].timeMs ?: continue
            if (ts <= positionMs + 120L) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    suspend fun resolveForTrack(
        context: Context,
        track: LibraryTrack,
        lrcUriOverride: Uri? = null,
    ): TrackLyrics? = withContext(Dispatchers.IO) {
        if (lrcUriOverride != null) {
            readUriText(context, lrcUriOverride)?.let { raw ->
                parseLyricsText(raw, "LRC")
            }?.let { return@withContext it }
        }

        val uri = track.uri ?: return@withContext null

        // 1. Check sibling .lrc for SAF tree documents or direct file URIs
        findSiblingLrcText(context, uri)?.let { raw ->
            parseLyricsText(raw, "LRC")
        }?.let { return@withContext it }

        // 2. Check embedded metadata tags (ID3v2 USLT, FLAC Vorbis comment, MP4 ©lyr, OGG)
        extractEmbeddedLyrics(context, uri)?.let { raw ->
            parseLyricsText(raw, "Embedded")
        }
    }

    private fun readUriText(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytesBounded(512 * 1024)
                if (bytes.isEmpty()) null else decodeBestText(bytes)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun findSiblingLrcText(context: Context, audioUri: Uri): String? {
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            val path = audioUri.path ?: return null
            val base = path.substringBeforeLast('.', path)
            listOf("$base.lrc", "$base.LRC").forEach { candidate ->
                val f = File(candidate)
                if (f.exists() && f.isFile) {
                    return try {
                        f.readText()
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            return null
        }

        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            try {
                val docId = DocumentsContract.getDocumentId(audioUri)
                if (docId.contains('.')) {
                    val siblingId = docId.substringBeforeLast('.') + ".lrc"
                    val siblingUri = DocumentsContract.buildDocumentUriUsingTree(audioUri, siblingId)
                    readUriText(context, siblingUri)?.let { return it }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun extractEmbeddedLyrics(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { rawStream ->
                val stream = BufferedInputStream(rawStream, 64 * 1024)
                stream.mark(64)
                val header = ByteArray(16)
                val read = stream.read(header)
                stream.reset()
                if (read < 4) return null

                when {
                    header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte() ->
                        parseId3v2Lyrics(stream)

                    header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() && header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte() ->
                        parseFlacVorbisLyrics(stream)

                    read >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte() ->
                        parseMp4Lyrics(stream)

                    header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() && header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte() ->
                        parseOggCommentLyrics(stream)

                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseId3v2Lyrics(stream: InputStream): String? {
        val header = ByteArray(10)
        if (stream.readExact(header) < 10) return null
        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = syncSafeInt(header, 6).coerceAtMost(2 * 1024 * 1024)
        if (tagSize <= 0) return null
        val tagBytes = stream.readBytesBounded(tagSize)

        var pos = 0
        if ((flags and 0x40) != 0 && tagBytes.size >= 4) {
            val extSize = if (majorVersion >= 4) syncSafeInt(tagBytes, 0) else int32Be(tagBytes, 0)
            pos += extSize.coerceAtLeast(4)
        }

        while (pos + 10 <= tagBytes.size) {
            val frameId = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
            if (frameId.all { it == '\u0000' }) break
            val frameSize = if (majorVersion >= 4) syncSafeInt(tagBytes, pos + 4) else int32Be(tagBytes, pos + 4)
            pos += 10
            if (frameSize <= 0 || pos + frameSize > tagBytes.size) break

            if (frameId == "USLT") {
                decodeUsltFrame(tagBytes, pos, frameSize)?.let { return it }
            } else if (frameId == "TXXX") {
                decodeTxxxLyricsFrame(tagBytes, pos, frameSize)?.let { return it }
            }
            pos += frameSize
        }
        return null
    }

    private fun decodeUsltFrame(data: ByteArray, offset: Int, len: Int): String? {
        if (len < 5) return null
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = id3Charset(encodingByte)
        val payloadStart = offset + 4 // skip encoding + 3-byte language
        val payloadEnd = offset + len
        if (payloadStart >= payloadEnd) return null
        val descEnd = findStringTerminator(data, payloadStart, payloadEnd, encodingByte == 1 || encodingByte == 2)
        val textStart = (descEnd + if (encodingByte == 1 || encodingByte == 2) 2 else 1).coerceAtMost(payloadEnd)
        if (textStart >= payloadEnd) return null
        return String(data, textStart, payloadEnd - textStart, charset).trim('\u0000', ' ', '\n', '\r').takeIf { it.isNotBlank() }
    }

    private fun decodeTxxxLyricsFrame(data: ByteArray, offset: Int, len: Int): String? {
        if (len < 3) return null
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = id3Charset(encodingByte)
        val isWide = encodingByte == 1 || encodingByte == 2
        val payloadStart = offset + 1
        val payloadEnd = offset + len
        val descEnd = findStringTerminator(data, payloadStart, payloadEnd, isWide)
        val desc = String(data, payloadStart, (descEnd - payloadStart).coerceAtLeast(0), charset).trim('\u0000')
        if (!desc.equals("LYRICS", ignoreCase = true) && !desc.equals("UNSYNCEDLYRICS", ignoreCase = true)) {
            return null
        }
        val valStart = (descEnd + if (isWide) 2 else 1).coerceAtMost(payloadEnd)
        if (valStart >= payloadEnd) return null
        return String(data, valStart, payloadEnd - valStart, charset).trim('\u0000', ' ', '\n', '\r').takeIf { it.isNotBlank() }
    }

    private fun parseFlacVorbisLyrics(stream: InputStream): String? {
        val marker = ByteArray(4)
        if (stream.readExact(marker) < 4) return null
        var isLast = false
        while (!isLast) {
            val hdr = ByteArray(4)
            if (stream.readExact(hdr) < 4) break
            val first = hdr[0].toInt() and 0xFF
            isLast = (first and 0x80) != 0
            val blockType = first and 0x7F
            val blockSize = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            if (blockSize < 0 || blockSize > 2 * 1024 * 1024) break

            if (blockType == 4) {
                val blockData = stream.readBytesBounded(blockSize)
                extractVorbisCommentLyrics(blockData)?.let { return it }
            } else {
                stream.skipFully(blockSize.toLong())
            }
        }
        return null
    }

    private fun extractVorbisCommentLyrics(data: ByteArray): String? {
        if (data.size < 8) return null
        var pos = 0
        val vendorLen = int32Le(data, pos)
        pos += 4
        if (vendorLen < 0 || pos + vendorLen + 4 > data.size) return null
        pos += vendorLen
        val count = int32Le(data, pos).coerceIn(0, 1024)
        pos += 4
        repeat(count) {
            if (pos + 4 > data.size) return null
            val entryLen = int32Le(data, pos)
            pos += 4
            if (entryLen <= 0 || pos + entryLen > data.size) return null
            val comment = String(data, pos, entryLen, Charsets.UTF_8)
            pos += entryLen
            val eqIdx = comment.indexOf('=')
            if (eqIdx > 0) {
                val key = comment.substring(0, eqIdx).trim().uppercase(Locale.US)
                if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "SYNCEDLYRICS") {
                    val value = comment.substring(eqIdx + 1).trim()
                    if (value.isNotBlank()) return value
                }
            }
        }
        return null
    }

    private fun parseOggCommentLyrics(stream: InputStream): String? {
        val bytes = stream.readBytesBounded(256 * 1024)
        val marker = "LYRICS=".toByteArray(Charsets.US_ASCII)
        val idx = indexOfBytesIgnoreCase(bytes, marker)
        if (idx < 0 || idx < 4) return null
        // Vorbis comment strings are preceded by 4-byte little-endian length
        val len = int32Le(bytes, idx - 4)
        if (len in 8..(128 * 1024) && idx + len <= bytes.size) {
            val full = String(bytes, idx, len, Charsets.UTF_8)
            return full.substringAfter('=', "").trim().takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun parseMp4Lyrics(stream: InputStream): String? {
        val bytes = stream.readBytesBounded(2 * 1024 * 1024)
        val lyrMarker = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        val idx = indexOfBytes(bytes, lyrMarker)
        if (idx < 4) return null
        val atomSize = int32Be(bytes, idx - 4)
        if (atomSize < 16 || idx - 4 + atomSize > bytes.size) return null
        val end = idx - 4 + atomSize
        var pos = idx + 4
        while (pos + 8 <= end) {
            val subSize = int32Be(bytes, pos)
            val subType = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            if (subSize < 8 || pos + subSize > end) break
            if (subType == "data" && subSize > 16) {
                return String(bytes, pos + 16, subSize - 16, Charsets.UTF_8)
                    .trim('\u0000', ' ')
                    .takeIf { it.isNotBlank() }
            }
            pos += subSize
        }
        return null
    }

    private fun id3Charset(code: Int): Charset = when (code) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    private fun findStringTerminator(data: ByteArray, start: Int, end: Int, wide: Boolean): Int {
        var i = start
        if (wide) {
            while (i + 1 < end) {
                if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) return i
                i += 2
            }
        } else {
            while (i < end) {
                if (data[i].toInt() == 0) return i
                i++
            }
        }
        return end
    }

    private fun decodeBestText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, Charsets.UTF_16BE)
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun syncSafeInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0x7F) shl 21) or
            ((b[offset + 1].toInt() and 0x7F) shl 14) or
            ((b[offset + 2].toInt() and 0x7F) shl 7) or
            (b[offset + 3].toInt() and 0x7F)

    private fun int32Be(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    private fun int32Le(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun indexOfBytesIgnoreCase(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                val a = haystack[i + j].toInt().toChar().uppercaseChar()
                val b = needle[j].toInt().toChar().uppercaseChar()
                if (a != b) continue@outer
            }
            return i
        }
        return -1
    }

    private fun InputStream.readExact(dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = read(dest, total, dest.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun InputStream.readBytesBounded(maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 16384))
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val n = read(buf, 0, minOf(buf.size, remaining))
            if (n < 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private fun InputStream.skipFully(count: Long) {
        var rem = count
        val buf = ByteArray(4096)
        while (rem > 0) {
            val skipped = skip(rem)
            if (skipped > 0) {
                rem -= skipped
            } else {
                val n = read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                if (n < 0) break
                rem -= n
            }
        }
    }
}
