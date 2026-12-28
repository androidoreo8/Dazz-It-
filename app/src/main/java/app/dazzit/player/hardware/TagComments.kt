package app.dazzit.player.hardware

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** Empty means no user comment. Null means the editor can't safely show or replace it. */
internal fun readUserComment(source: InputStream): String? = try {
    val input = source.buffered()
    input.mark(12)
    val head = input.readUpTo(12)
    input.reset()
    val magic = head.toString(Charsets.ISO_8859_1)
    val text = when {
        magic.startsWith("ID3") -> AudioTagWriter.readId3Comment(input)
        AudioTagWriter.isMpegFrame(head) -> ""
        magic.startsWith("fLaC") -> readFlacComment(input)
        magic.startsWith("OggS") -> OggTagPatcher.readComment(input)
        magic.startsWith("ftyp", 4) -> Mp4TagPatcher.readComment(input)
        magic.startsWith("RIFF") && magic.startsWith("WAVE", 8) -> readWavComment(input)
        magic.startsWith("DSD ") -> {
            val header = input.tagBytes(28)
            val offset = (readInt32Le(header, 20).toLong() and 0xFFFFFFFFL) or
                (readInt32Le(header, 24).toLong() shl 32)
            if (offset == 0L) "" else {
                if (offset < 28) unsafeTags("Invalid DSF tag position")
                input.skipTagBytes(offset - 28)
                AudioTagWriter.readId3Comment(input)
            }
        }
        else -> null
    }
    // Never present an editable prefix of a longer or compound value.
    text?.takeIf { it.length <= 4_000 && '\u0000' !in it }
} catch (_: java.io.IOException) {
    null
}

private fun readFlacComment(input: InputStream): String {
    input.tagBytes(4)
    var comment: String? = null
    var total = 0
    do {
        val header = input.tagBytes(4)
        val type = header[0].toInt() and 0x7F
        val size = readInt32Be(header, 0) and 0xFFFFFF
        if (total == 0 && (type != 0 || size != 34)) unsafeTags("Invalid FLAC header")
        total += size + 4
        if (total > 32 * 1024 * 1024) unsafeTags("Tags in this file are too large")
        if (type == 4) {
            if (comment != null) unsafeTags("Duplicate FLAC comment blocks")
            comment = VorbisComments.parse(input.tagBytes(size), 0).userComment()
        } else {
            input.skipTagBytes(size.toLong())
        }
    } while (header[0] >= 0)
    return comment.orEmpty()
}

private fun readWavComment(input: InputStream): String {
    val header = input.tagBytes(12)
    var left = (readInt32Le(header, 4).toLong() and 0xFFFFFFFFL) - 4
    var comment: String? = null
    while (left >= 8) {
        val chunk = input.tagBytes(8)
        val size = readInt32Le(chunk, 4).toLong() and 0xFFFFFFFFL
        val padding = size and 1L
        left -= 8 + size + padding
        if (left < 0) unsafeTags("Invalid WAV chunk")
        if (String(chunk, 0, 4, Charsets.ISO_8859_1).equals("id3 ", ignoreCase = true)) {
            if (comment != null || size > 32 * 1024 * 1024) unsafeTags("Unusual WAV tags")
            comment = AudioTagWriter.readId3Comment(input.tagBytes(size.toInt()).inputStream())
            input.skipTagBytes(padding)
        } else {
            input.skipTagBytes(size + padding)
        }
    }
    if (left != 0L) unsafeTags("Invalid WAV size")
    return comment.orEmpty()
}

internal fun InputStream.tagBytes(size: Int): ByteArray =
    readUpTo(size).also { if (it.size != size) unsafeTags("This file is cut short") }

internal fun InputStream.skipTagBytes(size: Long) {
    var left = size
    while (left > 0) {
        val skipped = skip(left)
        if (skipped <= 0) unsafeTags("Can't reach the tags in this file")
        left -= skipped
    }
}

internal fun decodeTagString(data: ByteArray, offset: Int, size: Int, charset: Charset): String =
    try {
        charset.newDecoder().decode(ByteBuffer.wrap(data, offset, size)).toString()
    } catch (_: CharacterCodingException) {
        unsafeTags("Invalid tag text")
    }

/** COMM = encoding, three language bytes, terminated descriptor, value.
 * Named descriptors (including iTunSMPB) belong to other players. A single
 * zero byte is not a terminator in either UTF-16 byte order. */
internal fun decodePlainComment(body: ByteArray): String? {
    if (body.size < 5) unsafeTags("Damaged comment")
    var pos = 4
    fun bom(): Charset? {
        if (pos + 2 > body.size) return null
        return when {
            body[pos] == (-1).toByte() && body[pos + 1] == (-2).toByte() -> Charsets.UTF_16LE
            body[pos] == (-2).toByte() && body[pos + 1] == (-1).toByte() -> Charsets.UTF_16BE
            else -> null
        }
    }
    val encoding = body[0].toInt()
    var charset = when (encoding) {
        0 -> Charsets.ISO_8859_1
        1 -> bom()?.also { pos += 2 }
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> unsafeTags("Unknown comment encoding")
    }
    val width = if (encoding == 1 || encoding == 2) 2 else 1
    if (pos + width > body.size) unsafeTags("Damaged comment")
    if ((pos until pos + width).any { body[it] != 0.toByte() }) return null
    pos += width
    if (pos == body.size) return ""
    if (encoding == 1) bom()?.let { charset = it; pos += 2 }
    return decodeTagString(body, pos, body.size - pos, charset ?: unsafeTags("Unknown byte order"))
        .trimEnd('\u0000')
}
