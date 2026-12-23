package app.dazzit.player.hardware

import android.content.Context
import android.net.Uri
import app.dazzit.player.core.LocalCodec
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.min

/**
 * Metadata facts parsed directly from binary container headers (public specs only).
 * Avoids Stagefright / MediaMetadataRetriever / MediaExtractor binder IPC on the fast path.
 * Never decodes PCM and never produces OutputStatus.
 */
data class ParsedAudioHeader(
    val codec: LocalCodec,
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
    val durationMs: Long,
    val bitrateKbps: Int = 0,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
)

object AudioHeaderReader {
    const val HEADER_READER_VERSION = 1

    private interface SeekableSource : Closeable {
        val lengthBytes: Long
        fun readAt(offset: Long, dst: ByteArray, count: Int): Int
    }

    private class ChannelSource(
        private val channel: FileChannel,
        private val closeable: Closeable,
    ) : SeekableSource {
        override val lengthBytes: Long = runCatching { channel.size() }.getOrDefault(0L)
        override fun readAt(offset: Long, dst: ByteArray, count: Int): Int {
            if (offset < 0L || count <= 0) return 0
            val buf = ByteBuffer.wrap(dst, 0, min(count, dst.size))
            var total = 0
            var pos = offset
            while (buf.hasRemaining()) {
                val n = channel.read(buf, pos)
                if (n <= 0) break
                total += n
                pos += n
            }
            return total
        }
        override fun close() {
            runCatching { closeable.close() }
        }
    }

    fun read(
        context: Context,
        uri: Uri,
        filePathHint: String? = null,
        displayNameHint: String? = null,
    ): ParsedAudioHeader? {
        val source = openSource(context, uri, filePathHint) ?: return null
        return source.use { src ->
            if (src.lengthBytes < 16L) return@use null
            val head = ByteArray(16)
            if (src.readAt(0L, head, 16) < 12) return@use null

            val ext = displayNameHint?.substringAfterLast('.', "")?.lowercase().orEmpty()
            val asAscii4 = String(head, 0, 4, Charsets.ISO_8859_1)
            val asAscii8to12 = String(head, 8, 4, Charsets.ISO_8859_1)
            val asAscii4to8 = String(head, 4, 4, Charsets.ISO_8859_1)

            when {
                asAscii4 == "fLaC" -> parseFlac(src, 0L)
                asAscii4 == "RIFF" && asAscii8to12 == "WAVE" -> parseWav(src)
                asAscii4to8 == "ftyp" -> parseMp4(src)
                asAscii4 == "OggS" -> parseOgg(src, ext)
                head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                    parseId3Wrapped(src, head)
                ext == "mp3" -> parseMp3(src, 0L)
                else -> null
            }
        }
    }

    private fun openSource(context: Context, uri: Uri, filePathHint: String?): SeekableSource? {
        if (!filePathHint.isNullOrBlank()) {
            val f = File(filePathHint)
            if (f.isFile && f.canRead()) {
                return runCatching {
                    val raf = RandomAccessFile(f, "r")
                    ChannelSource(raf.channel, raf)
                }.getOrNull()
            }
        }
        return runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
            val fis = FileInputStream(pfd.fileDescriptor)
            val src = ChannelSource(fis.channel, Closeable {
                runCatching { fis.close() }
                runCatching { pfd.close() }
            })
            if (src.lengthBytes <= 0L) {
                src.close()
                null
            } else src
        }.getOrNull()
    }

    // ---- FLAC ----
    private fun parseFlac(src: SeekableSource, startOffset: Long): ParsedAudioHeader? {
        var pos = startOffset + 4L
        var sampleRate = 0
        var channels = 2
        var bitDepth = 16
        var totalSamples = 0L
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        val hdr = ByteArray(4)

        var blocks = 0
        while (pos + 4L <= src.lengthBytes && blocks < 64) {
            if (src.readAt(pos, hdr, 4) < 4) break
            val isLast = (hdr[0].toInt() and 0x80) != 0
            val blockType = hdr[0].toInt() and 0x7F
            val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            pos += 4L
            if (blockType == 0 && len >= 18) {
                val buf = ByteArray(34)
                val n = src.readAt(pos, buf, min(len, 34))
                if (n >= 18) {
                    sampleRate = ((buf[10].toInt() and 0xFF) shl 12) or
                        ((buf[11].toInt() and 0xFF) shl 4) or
                        ((buf[12].toInt() and 0xFF) ushr 4)
                    channels = ((buf[12].toInt() and 0x0E) ushr 1) + 1
                    bitDepth = (((buf[12].toInt() and 0x01) shl 4) or ((buf[13].toInt() and 0xF0) ushr 4)) + 1
                    totalSamples = ((buf[13].toLong() and 0x0F) shl 32) or
                        ((buf[14].toLong() and 0xFF) shl 24) or
                        ((buf[15].toLong() and 0xFF) shl 16) or
                        ((buf[16].toLong() and 0xFF) shl 8) or
                        (buf[17].toLong() and 0xFF)
                }
            } else if (blockType == 4 && len in 8..262_144) {
                val vc = ByteArray(len)
                if (src.readAt(pos, vc, len) == len) {
                    val tags = parseVorbisComments(vc, 0, len)
                    title = tags["TITLE"] ?: title
                    artist = tags["ARTIST"] ?: artist
                    album = tags["ALBUM"] ?: album
                    albumArtist = tags["ALBUMARTIST"] ?: albumArtist
                }
            }
            // Skip PICTURE (6), PADDING, SEEKTABLE in O(1)
            pos += len.toLong()
            blocks++
            if (isLast || (sampleRate > 0 && title != null && artist != null)) break
        }
        if (sampleRate <= 0) return null
        val durationMs = if (totalSamples > 0L) (totalSamples * 1000L) / sampleRate else 0L
        val kbps = if (durationMs > 0L) ((src.lengthBytes * 8L) / durationMs).toInt() else 0
        return ParsedAudioHeader(
            codec = LocalCodec.FLAC,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels,
            durationMs = durationMs,
            bitrateKbps = kbps,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
        )
    }

    // ---- WAV ----
    private fun parseWav(src: SeekableSource): ParsedAudioHeader? {
        var pos = 12L
        var sampleRate = 0
        var channels = 2
        var bitDepth = 16
        var byteRate = 0L
        var dataBytes = 0L
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        val hdr = ByteArray(8)

        var chunks = 0
        while (pos + 8L <= src.lengthBytes && chunks < 64) {
            if (src.readAt(pos, hdr, 8) < 8) break
            val id = String(hdr, 0, 4, Charsets.ISO_8859_1)
            val size = readLeU32(hdr, 4)
            pos += 8L
            when (id) {
                "fmt " -> if (size >= 16L) {
                    val buf = ByteArray(min(size.toInt(), 40))
                    if (src.readAt(pos, buf, buf.size) >= 16) {
                        channels = readLeU16(buf, 2)
                        sampleRate = readLeU32(buf, 4).toInt()
                        byteRate = readLeU32(buf, 8)
                        bitDepth = readLeU16(buf, 14)
                        val fmtCode = readLeU16(buf, 0)
                        if (fmtCode == 0xFFFE && buf.size >= 20) {
                            val validBits = readLeU16(buf, 18)
                            if (validBits in 8..32) bitDepth = validBits
                        }
                    }
                }
                "data" -> dataBytes = size
                "LIST" -> if (size in 12L..65_536L) {
                    val listBuf = ByteArray(size.toInt())
                    if (src.readAt(pos, listBuf, listBuf.size) == listBuf.size &&
                        String(listBuf, 0, 4, Charsets.ISO_8859_1) == "INFO"
                    ) {
                        var ip = 4
                        while (ip + 8 <= listBuf.size) {
                            val subId = String(listBuf, ip, 4, Charsets.ISO_8859_1)
                            val subLen = readLeU32(listBuf, ip + 4).toInt()
                            ip += 8
                            if (subLen <= 0 || ip + subLen > listBuf.size) break
                            val value = String(listBuf, ip, subLen, Charsets.UTF_8).trimEnd('\u0000').trim()
                            when (subId) {
                                "INAM" -> if (value.isNotEmpty()) title = value
                                "IART" -> if (value.isNotEmpty()) artist = value
                                "IPRD" -> if (value.isNotEmpty()) album = value
                            }
                            ip += subLen + (subLen and 1)
                        }
                    }
                }
                "id3 ", "ID3 " -> if (size in 10L..262_144L) {
                    val id3Tags = parseId3v2At(src, pos)
                    title = id3Tags.title ?: title
                    artist = id3Tags.artist ?: artist
                    album = id3Tags.album ?: album
                }
            }
            val padded = size + (size and 1L)
            pos += padded
            chunks++
            if (sampleRate > 0 && dataBytes > 0L && title != null && artist != null) break
        }
        if (sampleRate <= 0) return null
        val durationMs = if (byteRate > 0L && dataBytes > 0L) (dataBytes * 1000L) / byteRate else 0L
        val kbps = ((byteRate * 8L) / 1000L).toInt()
        return ParsedAudioHeader(
            codec = LocalCodec.WAV,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels.coerceAtLeast(1),
            durationMs = durationMs,
            bitrateKbps = kbps,
            title = title,
            artist = artist,
            album = album,
        )
    }

    // ---- ID3v2 wrapper (MP3 or ID3-wrapped FLAC) ----
    private fun parseId3Wrapped(src: SeekableSource, head: ByteArray): ParsedAudioHeader? {
        val tagSize = readSyncsafe(head, 6)
        val afterTag = 10L + tagSize.toLong()
        if (afterTag + 4L <= src.lengthBytes) {
            val magic = ByteArray(4)
            if (src.readAt(afterTag, magic, 4) == 4 && String(magic, 0, 4, Charsets.ISO_8859_1) == "fLaC") {
                return parseFlac(src, afterTag)
            }
        }
        return parseMp3(src, 0L)
    }

    private data class Id3Tags(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val audioStart: Long = 0L,
    )

    private fun parseId3v2At(src: SeekableSource, offset: Long): Id3Tags {
        val hdr = ByteArray(10)
        if (src.readAt(offset, hdr, 10) < 10) return Id3Tags(audioStart = offset)
        if (hdr[0] != 'I'.code.toByte() || hdr[1] != 'D'.code.toByte() || hdr[2] != '3'.code.toByte()) {
            return Id3Tags(audioStart = offset)
        }
        val major = hdr[3].toInt() and 0xFF
        val tagSize = readSyncsafe(hdr, 6)
        val audioStart = offset + 10L + tagSize.toLong()
        val scanLimit = min(tagSize, 262_144)
        var pos = offset + 10L
        val end = pos + scanLimit
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        val fHdr = ByteArray(10)

        while (pos + 10L <= end && pos + 10L <= src.lengthBytes) {
            if (src.readAt(pos, fHdr, 10) < 10) break
            if (fHdr[0].toInt() == 0) break
            val frameId = String(fHdr, 0, 4, Charsets.ISO_8859_1)
            val fSize = if (major >= 4) readSyncsafe(fHdr, 4) else readBeU32(fHdr, 4).toInt()
            pos += 10L
            if (fSize <= 0 || fSize > 65_536) {
                pos += fSize.coerceAtLeast(0).toLong()
                continue
            }
            if (frameId == "TIT2" || frameId == "TPE1" || frameId == "TALB" || frameId == "TPE2") {
                val payload = ByteArray(fSize)
                if (src.readAt(pos, payload, fSize) == fSize) {
                    val value = decodeId3Text(payload)
                    if (!value.isNullOrBlank()) {
                        when (frameId) {
                            "TIT2" -> title = value
                            "TPE1" -> artist = value
                            "TALB" -> album = value
                            "TPE2" -> albumArtist = value
                        }
                    }
                }
            }
            // APIC and other huge frames skipped cleanly in O(1)
            pos += fSize.toLong()
            if (title != null && artist != null && album != null) break
        }
        return Id3Tags(title, artist, album, albumArtist, audioStart)
    }

    private fun parseMp3(src: SeekableSource, offset: Long): ParsedAudioHeader? {
        val tags = parseId3v2At(src, offset)
        val probeLen = min((src.lengthBytes - tags.audioStart).coerceAtLeast(0L), 16_384L).toInt()
        if (probeLen < 4) return null
        val probe = ByteArray(probeLen)
        val readN = src.readAt(tags.audioStart, probe, probeLen)
        val mp3Rates = intArrayOf(44_100, 48_000, 32_000, 0)
        val mp3V1L3Bitrates = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
        for (i in 0 until readN - 4) {
            val b0 = probe[i].toInt() and 0xFF
            val b1 = probe[i + 1].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                val verBits = (b1 ushr 3) and 0x03
                val layerBits = (b1 ushr 1) and 0x03
                if (verBits == 1 || layerBits != 1) continue
                val b2 = probe[i + 2].toInt() and 0xFF
                val b3 = probe[i + 3].toInt() and 0xFF
                val brIdx = (b2 ushr 4) and 0x0F
                val srIdx = (b2 ushr 2) and 0x03
                if (brIdx == 0 || brIdx == 15 || srIdx == 3) continue
                val isV1 = verBits == 3
                val sr = if (isV1) mp3Rates[srIdx] else if (verBits == 2) mp3Rates[srIdx] / 2 else mp3Rates[srIdx] / 4
                val channels = if (((b3 ushr 6) and 0x03) == 3) 1 else 2
                val kbps = mp3V1L3Bitrates[brIdx]
                val audioBytes = (src.lengthBytes - tags.audioStart).coerceAtLeast(0L)
                var durationMs = if (kbps > 0) (audioBytes * 8L) / kbps else 0L
                val sideInfo = if (isV1) (if (channels == 1) 17 else 32) else (if (channels == 1) 9 else 17)
                val xingOff = i + 4 + sideInfo
                if (xingOff + 12 <= readN) {
                    val mark = String(probe, xingOff, 4, Charsets.ISO_8859_1)
                    if (mark == "Xing" || mark == "Info") {
                        val flags = readBeU32(probe, xingOff + 4).toInt()
                        if ((flags and 0x01) != 0 && xingOff + 12 <= readN) {
                            val frames = readBeU32(probe, xingOff + 8)
                            val spf = if (isV1) 1152L else 576L
                            if (frames > 0L && sr > 0) {
                                durationMs = (frames * spf * 1000L) / sr
                            }
                        }
                    }
                }
                return ParsedAudioHeader(
                    codec = LocalCodec.MP3,
                    sampleRate = sr,
                    bitDepth = 16,
                    channels = channels,
                    durationMs = durationMs,
                    bitrateKbps = kbps,
                    title = tags.title,
                    artist = tags.artist,
                    album = tags.album,
                    albumArtist = tags.albumArtist,
                )
            }
        }
        return null
    }

    // ---- MP4 / M4A / ALAC ----
    private fun parseMp4(src: SeekableSource): ParsedAudioHeader? {
        var pos = 0L
        val hdr = ByteArray(16)
        while (pos + 8L <= src.lengthBytes) {
            val n = src.readAt(pos, hdr, min(16, (src.lengthBytes - pos).toInt()))
            if (n < 8) break
            var size = readBeU32(hdr, 0)
            val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
            var hdrLen = 8L
            if (size == 1L && n >= 16) {
                size = readBeU64(hdr, 8)
                hdrLen = 16L
            } else if (size == 0L) {
                size = src.lengthBytes - pos
            }
            if (size < hdrLen) break
            if (type == "moov" && size in 16L..2_097_152L) {
                val moovLen = (size - hdrLen).toInt()
                val moov = ByteArray(moovLen)
                if (src.readAt(pos + hdrLen, moov, moovLen) == moovLen) {
                    return parseMoov(moov, src.lengthBytes)
                }
                break
            }
            // Skip mdat in O(1)
            pos += size
        }
        return null
    }

    private fun parseMoov(buf: ByteArray, fileSize: Long): ParsedAudioHeader? {
        var codec = LocalCodec.AAC
        var sampleRate = 44_100
        var bitDepth = 16
        var channels = 2
        var durationMs = 0L
        var foundAudio = false
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null

        fun walk(start: Int, end: Int) {
            var p = start
            while (p + 8 <= end) {
                val sz = readBeU32(buf, p).toInt()
                if (sz < 8 || p + sz > end) break
                val type = String(buf, p + 4, 4, Charsets.ISO_8859_1)
                val body = p + 8
                val boxEnd = p + sz
                when (type) {
                    "mvhd" -> if (sz >= 28) {
                        val ver = buf[body].toInt() and 0xFF
                        if (ver == 0 && body + 20 <= boxEnd) {
                            val ts = readBeU32(buf, body + 12)
                            val dur = readBeU32(buf, body + 16)
                            if (ts > 0L) durationMs = (dur * 1000L) / ts
                        } else if (ver == 1 && body + 32 <= boxEnd) {
                            val ts = readBeU32(buf, body + 20)
                            val dur = readBeU64(buf, body + 24)
                            if (ts > 0L) durationMs = (dur * 1000L) / ts
                        }
                    }
                    "trak", "mdia", "minf", "stbl", "udta", "ilst" -> walk(body, boxEnd)
                    "meta" -> if (body + 4 <= boxEnd) walk(body + 4, boxEnd)
                    "stsd" -> if (body + 16 <= boxEnd) {
                        val entryStart = body + 8
                        val eSz = readBeU32(buf, entryStart).toInt()
                        if (eSz >= 36 && entryStart + eSz <= boxEnd) {
                            val fmt = String(buf, entryStart + 4, 4, Charsets.ISO_8859_1)
                            if (fmt == "alac") {
                                codec = LocalCodec.ALAC
                                foundAudio = true
                                channels = readBeU16(buf, entryStart + 24)
                                sampleRate = (readBeU32(buf, entryStart + 32) ushr 16).toInt()
                                // Inner alac cookie carries exact bit depth / channels / sample rate
                                val cookieIdx = entryStart + 36
                                if (cookieIdx + 36 <= entryStart + eSz &&
                                    String(buf, cookieIdx + 4, 4, Charsets.ISO_8859_1) == "alac"
                                ) {
                                    bitDepth = buf[cookieIdx + 17].toInt() and 0xFF
                                    channels = buf[cookieIdx + 21].toInt() and 0xFF
                                    val exactSr = readBeU32(buf, cookieIdx + 32).toInt()
                                    if (exactSr in 8_000..768_000) sampleRate = exactSr
                                }
                            } else if (fmt == "mp4a") {
                                codec = LocalCodec.AAC
                                foundAudio = true
                                channels = readBeU16(buf, entryStart + 24)
                                sampleRate = (readBeU32(buf, entryStart + 32) ushr 16).toInt()
                            }
                        }
                    }
                    "©nam", "©ART", "©alb", "aART" -> if (body + 16 <= boxEnd) {
                        val dataSz = readBeU32(buf, body).toInt()
                        val dataType = String(buf, body + 4, 4, Charsets.ISO_8859_1)
                        if (dataType == "data" && dataSz > 16 && body + dataSz <= boxEnd) {
                            val value = String(buf, body + 16, dataSz - 16, Charsets.UTF_8).trim()
                            if (value.isNotEmpty()) {
                                when (type) {
                                    "©nam" -> title = value
                                    "©ART" -> artist = value
                                    "©alb" -> album = value
                                    "aART" -> albumArtist = value
                                }
                            }
                        }
                    }
                }
                p = boxEnd
            }
        }
        walk(0, buf.size)
        if (!foundAudio || sampleRate <= 0) return null
        val kbps = if (durationMs > 0L) ((fileSize * 8L) / durationMs).toInt() else 0
        return ParsedAudioHeader(
            codec = codec,
            sampleRate = sampleRate,
            bitDepth = bitDepth.coerceIn(8, 32),
            channels = channels.coerceAtLeast(1),
            durationMs = durationMs,
            bitrateKbps = kbps,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
        )
    }

    // ---- OGG (Opus / Vorbis) ----
    private fun parseOgg(src: SeekableSource, ext: String): ParsedAudioHeader? {
        val len = min(src.lengthBytes, 65_536L).toInt()
        val buf = ByteArray(len)
        val n = src.readAt(0L, buf, len)
        if (n < 64) return null
        val s = String(buf, 0, min(n, 256), Charsets.ISO_8859_1)
        val isOpus = s.contains("OpusHead") || ext == "opus"
        val isVorbis = s.contains("vorbis")
        if (!isOpus && !isVorbis) return null

        val sr = if (isOpus) 48_000 else run {
            val idx = s.indexOf("\u0001vorbis")
            if (idx >= 0 && idx + 16 <= n) readLeU32(buf, idx + 12).toInt() else 44_100
        }
        val channels = if (isOpus) {
            val idx = s.indexOf("OpusHead")
            if (idx >= 0 && idx + 10 <= n) buf[idx + 9].toInt() and 0xFF else 2
        } else 2

        return ParsedAudioHeader(
            codec = if (isOpus) LocalCodec.OPUS else LocalCodec.OGG,
            sampleRate = sr.coerceIn(8_000, 192_000),
            bitDepth = 16,
            channels = channels.coerceAtLeast(1),
            durationMs = 0L, // MediaStore supplies durationMsHint in 0 extra I/O
        )
    }

    // ---- Shared binary helpers ----
    private fun parseVorbisComments(buf: ByteArray, offset: Int, length: Int): Map<String, String> {
        val out = HashMap<String, String>()
        var p = offset
        val end = offset + length
        if (p + 4 > end) return out
        val vendorLen = readLeU32(buf, p).toInt()
        p += 4 + vendorLen.coerceAtLeast(0)
        if (p + 4 > end) return out
        val count = readLeU32(buf, p).toInt().coerceIn(0, 256)
        p += 4
        for (i in 0 until count) {
            if (p + 4 > end) break
            val entryLen = readLeU32(buf, p).toInt()
            p += 4
            if (entryLen <= 0 || p + entryLen > end) break
            if (entryLen <= 8_192) {
                val str = String(buf, p, entryLen, Charsets.UTF_8)
                val eq = str.indexOf('=')
                if (eq > 0) {
                    val key = str.substring(0, eq).uppercase()
                    val value = str.substring(eq + 1).trim()
                    if (value.isNotEmpty()) out[key] = value
                }
            }
            p += entryLen
        }
        return out
    }

    private fun decodeId3Text(payload: ByteArray): String? {
        if (payload.size <= 1) return null
        val enc = payload[0].toInt() and 0xFF
        val charset = when (enc) {
            1, 2 -> Charsets.UTF_16
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return runCatching {
            String(payload, 1, payload.size - 1, charset).trimEnd('\u0000').trim()
        }.getOrNull()
    }

    private fun readSyncsafe(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or
            ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or
            (b[o + 3].toInt() and 0x7F)

    private fun readBeU16(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun readBeU32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or
            ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or
            (b[o + 3].toLong() and 0xFF)

    private fun readBeU64(b: ByteArray, o: Int): Long =
        (readBeU32(b, o) shl 32) or readBeU32(b, o + 4)

    private fun readLeU16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun readLeU32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or
            ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or
            ((b[o + 3].toLong() and 0xFF) shl 24)
}
