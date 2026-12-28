package app.dazzit.player.hardware

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

/**
 * Rewrites the comment header of Ogg Vorbis and Opus files (RFC 3533, RFC 7845).
 * Audio packets are copied untouched; only their page numbers and checksums change.
 */
internal object OggTagPatcher {
    private const val HEADER = 27
    private const val MAX_HEADER_BYTES = 32 * 1024 * 1024
    private const val PICTURE = "METADATA_BLOCK_PICTURE"

    private class Headers(
        val first: OggPage,
        val packets: MutableList<ByteArray>,
        val pages: Int,
        val opus: Boolean,
    ) {
        val prefix = (if (opus) "OpusTags" else "\u0003vorbis").toByteArray(Charsets.ISO_8859_1)
        val comments: VorbisComments

        init {
            val packet = packets.first()
            if (!packet.copyOf(prefix.size).contentEquals(prefix)) unsafeTags("Tags in this file are damaged")
            comments = VorbisComments.parse(packet, prefix.size)
        }
    }

    fun readComment(input: InputStream) = readHeaders(input).comments.userComment()

    private fun readHeaders(input: InputStream): Headers {
        val first = readPage(input) ?: unsafeTags("This file is empty")
        val opus = first.startsWith("OpusHead")
        val vorbis = first.startsWith("\u0001vorbis")
        if (!first.isStart || !(opus || vorbis)) unsafeTags("This kind of Ogg file can't be edited")

        // Vorbis: comments then codec setup. Opus: comments only.
        val packetCount = if (vorbis) 2 else 1
        val packets = mutableListOf<ByteArray>()
        val packet = ByteArrayOutputStream()
        var headerPages = 0
        var headerBytes = 0
        while (packets.size < packetCount) {
            val page = readPage(input) ?: unsafeTags("This file is cut short")
            if (page.serial != first.serial || page.isStart) unsafeTags("Ogg files with several streams can't be edited")
            headerPages++
            headerBytes += page.raw.size
            if (headerBytes > MAX_HEADER_BYTES) unsafeTags("Tags in this file are too large")
            var pos = page.bodyStart
            repeat(page.segments) { i ->
                if (packets.size == packetCount) unsafeTags("This Ogg file has an unusual layout")
                val size = page.raw[HEADER + i].toInt() and 0xFF
                packet.write(page.raw, pos, size)
                pos += size
                if (size < 255) {
                    packets += packet.toByteArray()
                    packet.reset()
                }
            }
        }

        return Headers(first, packets, headerPages, opus)
    }

    fun patch(input: InputStream, out: OutputStream, edit: TagEdit) {
        val headers = readHeaders(input)
        val first = headers.first
        val packets = headers.packets
        packets[0] = headers.patchComments(edit)
        val newPages = paginate(packets, first.serial, first.sequence + 1)
        out.write(first.raw)
        newPages.forEach { out.write(it) }

        val shift = newPages.size - headers.pages
        var ended = first.isEnd
        while (true) {
            val page = readPage(input) ?: break
            if (!ended && page.serial != first.serial) unsafeTags("Ogg files with several streams can't be edited")
            if (!ended) {
                if (shift != 0) page.renumber(page.sequence + shift)
                ended = page.isEnd
            }
            out.write(page.raw)
        }
    }

    private fun Headers.patchComments(edit: TagEdit): ByteArray {
        val packet = packets.first()
        comments.apply(edit)
        edit.cover?.let { cover ->
            comments.fields.remove("COVERART")
            comments.fields.remove("COVERARTMIME")
            val kept = comments.fields.remove(PICTURE).orEmpty().filter { encoded ->
                runCatching { !isMainCover(Base64.getMimeDecoder().decode(encoded)) }.getOrDefault(false)
            }
            comments.fields[PICTURE] =
                (listOf(Base64.getEncoder().encodeToString(encodePictureBlock(cover))) + kept).toMutableList()
        }
        val tail = when {
            !opus -> byteArrayOf(1) // Vorbis framing bit
            // RFC 7845: data after the comments must be kept when its first bit is set; otherwise it's padding.
            comments.end < packet.size && (packet[comments.end].toInt() and 1) == 1 ->
                packet.copyOfRange(comments.end, packet.size)
            else -> ByteArray(0)
        }
        return prefix + comments.encode() + tail
    }

    private fun paginate(packets: List<ByteArray>, serial: Int, firstSequence: Int): List<ByteArray> {
        val body = ByteArrayOutputStream()
        val lacing = mutableListOf<Int>()
        packets.forEach { packet ->
            body.write(packet)
            repeat(packet.size / 255) { lacing += 255 }
            lacing += packet.size % 255
        }
        val data = body.toByteArray()
        var pos = 0
        var continued = false
        return lacing.chunked(255).mapIndexed { index, segments ->
            val size = segments.sum()
            val page = ByteArray(HEADER + segments.size + size)
            "OggS".toByteArray(Charsets.ISO_8859_1).copyInto(page)
            page[5] = if (continued) 1 else 0
            // Header pages sit at position 0; -1 marks a page on which no packet ends.
            if (segments.none { it < 255 }) page.fill(0xFF.toByte(), 6, 14)
            int32Le(serial).copyInto(page, 14)
            page[26] = segments.size.toByte()
            segments.forEachIndexed { i, value -> page[HEADER + i] = value.toByte() }
            data.copyInto(page, HEADER + segments.size, pos, pos + size)
            pos += size
            continued = segments.last() == 255
            OggPage(page).also { it.renumber(firstSequence + index) }.raw
        }
    }

    private fun readPage(input: InputStream): OggPage? {
        val header = input.readUpTo(HEADER)
        if (header.isEmpty()) return null
        if (header.size < HEADER || String(header, 0, 4, Charsets.ISO_8859_1) != "OggS" || header[4] != 0.toByte()) {
            unsafeTags("This Ogg file is damaged")
        }
        val segments = header[26].toInt() and 0xFF
        val table = input.readUpTo(segments)
        val body = input.readUpTo(table.sumOf { it.toInt() and 0xFF })
        val page = OggPage(header + table + body)
        // Renumbering writes a new checksum, which would hide existing damage from players.
        if (table.size < segments || !page.isIntact()) unsafeTags("This Ogg file is damaged")
        return page
    }

    private class OggPage(val raw: ByteArray) {
        val isStart get() = (raw[5].toInt() and 2) != 0
        val isEnd get() = (raw[5].toInt() and 4) != 0
        val serial get() = readInt32Le(raw, 14)
        val sequence get() = readInt32Le(raw, 18)
        val segments get() = raw[26].toInt() and 0xFF
        val bodyStart get() = HEADER + segments

        fun startsWith(magic: String): Boolean =
            raw.size >= bodyStart + magic.length &&
                String(raw, bodyStart, magic.length, Charsets.ISO_8859_1) == magic

        fun renumber(sequence: Int) {
            int32Le(sequence).copyInto(raw, 18)
            int32Le(checksum()).copyInto(raw, 22)
        }

        fun isIntact(): Boolean {
            val bodySize = (HEADER until minOf(bodyStart, raw.size)).sumOf { raw[it].toInt() and 0xFF }
            return raw.size == bodyStart + bodySize && readInt32Le(raw, 22) == checksum()
        }

        /** CRC-32 with polynomial 0x04C11DB7, computed as if the checksum field were zero. */
        private fun checksum(): Int {
            var crc = 0
            raw.forEachIndexed { i, byte ->
                val value = if (i in 22..25) 0 else byte.toInt() and 0xFF
                crc = (crc shl 8) xor CRC_TABLE[(crc ushr 24) xor value]
            }
            return crc
        }
    }

    private val CRC_TABLE = IntArray(256) { i ->
        var value = i shl 24
        repeat(8) { value = if (value < 0) (value shl 1) xor 0x04C11DB7 else value shl 1 }
        value
    }
}

/** Reads [count] bytes, or fewer at the end of the stream. */
internal fun InputStream.readUpTo(count: Int): ByteArray {
    val buffer = ByteArray(count)
    var filled = 0
    while (filled < count) {
        val read = read(buffer, filled, count - filled)
        if (read < 0) return buffer.copyOf(filled)
        filled += read
    }
    return buffer
}
