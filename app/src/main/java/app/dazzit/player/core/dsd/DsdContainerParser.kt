package app.dazzit.player.core.dsd

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import java.io.InputStream
import java.nio.charset.StandardCharsets

data class DsdMetadata(
    val codec: LocalCodec,
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val blockSizePerChannel: Int,
    val dataOffsetBytes: Long,
    val dataSizeBytes: Long,
    val sampleCountPerChannel: Long,
    val lsbFirst: Boolean,
    val id3OffsetBytes: Long = 0L,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
) {
    val durationMs: Long
        get() = if (sampleRateHz <= 0) 0L else (sampleCountPerChannel * 1000L) / sampleRateHz.toLong()

    val dopPcmSampleRateHz: Int
        get() = sampleRateHz / 16

    val bitrateKbps: Int
        get() = ((sampleRateHz.toLong() * channels.toLong()) / 1000L).toInt()

    fun toAudioFormat(): AudioFormat = AudioFormat(
        sampleRate = sampleRateHz,
        bitDepth = 1,
        channels = channels,
    )
}

/**
 * Clean-room parser for Sony DSF and Philips DSDIFF (.dff) containers based on
 * published file format specifications.
 */
object DsdContainerParser {

    fun parseFromHeaderBytes(
        bytes: ByteArray,
        trailingMetadataBytes: ByteArray? = null,
    ): DsdMetadata? {
        if (bytes.size >= 4 && matchesAscii(bytes, 0, "DSD ")) {
            return parseDsf(bytes, trailingMetadataBytes)
        }
        if (bytes.size >= 16 && matchesAscii(bytes, 0, "FRM8") && matchesAscii(bytes, 12, "DSD ")) {
            return parseDff(bytes)
        }
        return null
    }

    fun inspectStream(
        openStream: () -> InputStream?,
    ): DsdMetadata? {
        val header = ByteArray(8192)
        val readCount = openStream()?.use { input ->
            readFullyUpTo(input, header, header.size)
        } ?: return null
        if (readCount < 16) return null
        val trimmedHeader = if (readCount == header.size) header else header.copyOf(readCount)
        val initial = parseFromHeaderBytes(trimmedHeader) ?: return null

        // If DSF points to an ID3v2 tag later in the file, seek directly when possible (O(1)).
        if (initial.codec == LocalCodec.DSF && initial.id3OffsetBytes > 0L) {
            val id3Tags = openStream()?.use { input ->
                val sought = if (input is java.io.FileInputStream) {
                    try {
                        input.channel.position(initial.id3OffsetBytes)
                        true
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    false
                }
                if (!sought) {
                    skipFully(input, initial.id3OffsetBytes)
                }
                val tagBuf = ByteArray(32 * 1024)
                val n = readFullyUpTo(input, tagBuf, tagBuf.size)
                if (n > 10) parseId3v2BasicTags(tagBuf, n) else null
            }
            if (id3Tags != null) {
                return initial.copy(
                    title = id3Tags.title ?: initial.title,
                    artist = id3Tags.artist ?: initial.artist,
                    album = id3Tags.album ?: initial.album,
                )
            }
        }
        return initial
    }

    private fun parseDsf(bytes: ByteArray, trailingId3: ByteArray?): DsdMetadata? {
        if (bytes.size < 92) return null
        val dsdChunkSize = readLeU64(bytes, 4).toInt()
        if (dsdChunkSize < 28 || bytes.size < dsdChunkSize + 52 + 12) return null
        val id3Offset = readLeU64(bytes, 20)

        val fmtOff = dsdChunkSize
        if (!matchesAscii(bytes, fmtOff, "fmt ")) return null
        val fmtSize = readLeU64(bytes, fmtOff + 4).toInt()
        if (fmtSize < 52 || bytes.size < fmtOff + fmtSize + 12) return null

        val formatId = readLeU32(bytes, fmtOff + 16).toInt()
        if (formatId != 0) return null
        val channels = readLeU32(bytes, fmtOff + 24).toInt()
        val sampleRate = readLeU32(bytes, fmtOff + 28).toInt()
        val bitsPerSample = readLeU32(bytes, fmtOff + 32).toInt()
        val sampleCount = readLeU64(bytes, fmtOff + 36)
        val blockSize = readLeU32(bytes, fmtOff + 44).toInt()

        if (channels !in 1..8 || sampleRate < 44_100 || blockSize <= 0) return null
        if (bitsPerSample != 1 && bitsPerSample != 8) return null

        val dataOff = fmtOff + fmtSize
        if (!matchesAscii(bytes, dataOff, "data")) return null
        val dataChunkSize = readLeU64(bytes, dataOff + 4)
        val payloadOffset = (dataOff + 12).toLong()
        val payloadSize = (dataChunkSize - 12L).coerceAtLeast(0L)

        val tags = if (trailingId3 != null && trailingId3.size > 10) {
            parseId3v2BasicTags(trailingId3, trailingId3.size)
        } else null

        return DsdMetadata(
            codec = LocalCodec.DSF,
            sampleRateHz = sampleRate,
            channels = channels,
            bitsPerSample = bitsPerSample,
            blockSizePerChannel = blockSize,
            dataOffsetBytes = payloadOffset,
            dataSizeBytes = payloadSize,
            sampleCountPerChannel = sampleCount,
            lsbFirst = bitsPerSample == 1,
            id3OffsetBytes = id3Offset,
            title = tags?.title,
            artist = tags?.artist,
            album = tags?.album,
        )
    }

    private fun parseDff(bytes: ByteArray): DsdMetadata? {
        if (bytes.size < 16) return null
        var pos = 16
        var sampleRate = 0
        var channels = 0
        var dstCompressed = false
        var dataOffset: Long? = null
        var dataSize = 0L
        var title: String? = null
        var artist: String? = null

        while (pos + 12 <= bytes.size) {
            val ckSize = readBeU64(bytes, pos + 4)
            val bodyStart = pos + 12
            if (matchesAscii(bytes, pos, "DSD ")) {
                dataOffset = bodyStart.toLong()
                dataSize = ckSize
                break
            }
            val safeSize = ckSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val padded = safeSize + (safeSize and 1)
            if (bodyStart + padded > bytes.size || padded < 0) break

            if (matchesAscii(bytes, pos, "PROP") && safeSize >= 4 && matchesAscii(bytes, bodyStart, "SND ")) {
                var p = bodyStart + 4
                val end = bodyStart + safeSize
                while (p + 12 <= end) {
                    val sSize = readBeU64(bytes, p + 4).coerceAtMost((end - p).toLong()).toInt()
                    val sBody = p + 12
                    if (sBody + sSize > end || sSize < 0) break
                    when {
                        matchesAscii(bytes, p, "FS  ") && sSize >= 4 -> {
                            sampleRate = readBeU32(bytes, sBody).toInt()
                        }
                        matchesAscii(bytes, p, "CHNL") && sSize >= 2 -> {
                            channels = readBeU16(bytes, sBody)
                        }
                        matchesAscii(bytes, p, "CMPR") && sSize >= 4 -> {
                            if (matchesAscii(bytes, sBody, "DST ")) {
                                dstCompressed = true
                            }
                        }
                    }
                    p = sBody + sSize + (sSize and 1)
                }
            } else if (matchesAscii(bytes, pos, "DIIN")) {
                var p = bodyStart
                val end = bodyStart + safeSize
                while (p + 12 <= end) {
                    val sSize = readBeU64(bytes, p + 4).coerceAtMost((end - p).toLong()).toInt()
                    val sBody = p + 12
                    if (sBody + sSize > end || sSize < 4) break
                    val textLen = readBeU32(bytes, sBody).toInt().coerceIn(0, sSize - 4)
                    val text = String(bytes, sBody + 4, textLen, StandardCharsets.UTF_8).trim().ifBlank { null }
                    when {
                        matchesAscii(bytes, p, "DITI") -> title = text
                        matchesAscii(bytes, p, "DIAR") -> artist = text
                    }
                    p = sBody + sSize + (sSize and 1)
                }
            }
            pos = bodyStart + padded
        }

        if (dstCompressed || dataOffset == null || sampleRate <= 0 || channels !in 1..8) return null
        val sampleCountPerCh = (dataSize / channels.toLong()) * 8L
        return DsdMetadata(
            codec = LocalCodec.DFF,
            sampleRateHz = sampleRate,
            channels = channels,
            bitsPerSample = 1,
            blockSizePerChannel = 1,
            dataOffsetBytes = dataOffset,
            dataSizeBytes = dataSize,
            sampleCountPerChannel = sampleCountPerCh,
            lsbFirst = false,
            title = title,
            artist = artist,
            album = null,
        )
    }

    private data class BasicId3(val title: String?, val artist: String?, val album: String?)

    private fun parseId3v2BasicTags(buf: ByteArray, len: Int): BasicId3? {
        if (len < 10 || buf[0] != 'I'.code.toByte() || buf[1] != 'D'.code.toByte() || buf[2] != '3'.code.toByte()) {
            return null
        }
        val major = buf[3].toInt() and 0xFF
        if (major !in 3..4) return null
        val tagSize = ((buf[6].toInt() and 0x7F) shl 21) or
            ((buf[7].toInt() and 0x7F) shl 14) or
            ((buf[8].toInt() and 0x7F) shl 7) or
            (buf[9].toInt() and 0x7F)
        val limit = (10 + tagSize).coerceAtMost(len)
        var pos = 10
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        while (pos + 10 <= limit) {
            if (buf[pos] == 0.toByte()) break
            val frameId = String(buf, pos, 4, StandardCharsets.US_ASCII)
            val frameSize = if (major == 4) {
                ((buf[pos + 4].toInt() and 0x7F) shl 21) or
                    ((buf[pos + 5].toInt() and 0x7F) shl 14) or
                    ((buf[pos + 6].toInt() and 0x7F) shl 7) or
                    (buf[pos + 7].toInt() and 0x7F)
            } else {
                ((buf[pos + 4].toInt() and 0xFF) shl 24) or
                    ((buf[pos + 5].toInt() and 0xFF) shl 16) or
                    ((buf[pos + 6].toInt() and 0xFF) shl 8) or
                    (buf[pos + 7].toInt() and 0xFF)
            }
            val bodyStart = pos + 10
            if (frameSize <= 0 || bodyStart + frameSize > limit) break
            when (frameId) {
                "TIT2" -> title = decodeId3Text(buf, bodyStart, frameSize)
                "TPE1" -> artist = decodeId3Text(buf, bodyStart, frameSize)
                "TALB" -> album = decodeId3Text(buf, bodyStart, frameSize)
            }
            pos = bodyStart + frameSize
        }
        return BasicId3(title, artist, album)
    }

    private fun decodeId3Text(buf: ByteArray, offset: Int, len: Int): String? {
        if (len <= 1) return null
        val enc = buf[offset].toInt() and 0xFF
        val charset = when (enc) {
            0 -> StandardCharsets.ISO_8859_1
            1 -> StandardCharsets.UTF_16
            2 -> StandardCharsets.UTF_16BE
            3 -> StandardCharsets.UTF_8
            else -> StandardCharsets.UTF_8
        }
        return String(buf, offset + 1, len - 1, charset)
            .trim('\u0000', ' ', '\t', '\r', '\n')
            .ifBlank { null }
    }

    fun skipFully(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val scratch = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val r = input.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (r <= 0) break
                remaining -= r.toLong()
            }
        }
    }

    fun readFullyUpTo(input: InputStream, dst: ByteArray, count: Int): Int {
        var total = 0
        while (total < count) {
            val n = input.read(dst, total, count - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun matchesAscii(b: ByteArray, offset: Int, ascii: String): Boolean {
        if (offset + ascii.length > b.size) return false
        for (i in ascii.indices) {
            if (b[offset + i] != ascii[i].code.toByte()) return false
        }
        return true
    }

    private fun readLeU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFFL)) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)

    private fun readLeU64(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFFL)) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24) or
            ((b[off + 4].toLong() and 0xFFL) shl 32) or
            ((b[off + 5].toLong() and 0xFFL) shl 40) or
            ((b[off + 6].toLong() and 0xFFL) shl 48) or
            ((b[off + 7].toLong() and 0xFFL) shl 56)

    private fun readBeU16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun readBeU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFFL) shl 24) or
            ((b[off + 1].toLong() and 0xFFL) shl 16) or
            ((b[off + 2].toLong() and 0xFFL) shl 8) or
            (b[off + 3].toLong() and 0xFFL)

    private fun readBeU64(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFFL) shl 56) or
            ((b[off + 1].toLong() and 0xFFL) shl 48) or
            ((b[off + 2].toLong() and 0xFFL) shl 40) or
            ((b[off + 3].toLong() and 0xFFL) shl 32) or
            ((b[off + 4].toLong() and 0xFFL) shl 24) or
            ((b[off + 5].toLong() and 0xFFL) shl 16) or
            ((b[off + 6].toLong() and 0xFFL) shl 8) or
            (b[off + 7].toLong() and 0xFFL)
}
