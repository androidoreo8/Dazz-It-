package app.dazzit.player.hardware

import java.io.ByteArrayOutputStream
import java.io.IOException

/** Tag fields to write. Null leaves a field alone; blank text or 0 removes it. */
class TagEdit(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val track: Int? = null,
    val trackTotal: Int? = null,
    val disc: Int? = null,
    val discTotal: Int? = null,
    val comment: String? = null,
    val lyrics: String? = null,
    val cover: ByteArray? = null,
    val replaceLyrics: Boolean = true,
) {
    val isEmpty: Boolean
        get() = listOf(
            title, artist, album, albumArtist, genre, year, track, trackTotal,
            disc, discTotal, comment, lyrics, cover,
        ).all { it == null }
}

/** Only a no-replacement lyrics save can raise this, before the original is touched. */
internal class ExistingLyricsException : IOException()

/** The file can't be edited safely. Nothing has been written to it when this is thrown. */
internal class TagFormatException(message: String) : IOException(message)

internal fun unsafeTags(message: String): Nothing = throw TagFormatException(message)

/** Merges "3/12" style numbering, keeping whichever half the edit leaves alone. Null means no numbering is left. */
internal fun mergeNumbering(existing: String?, number: Int?, total: Int?): String? {
    val parts = existing.orEmpty().split('/')
    val n = number ?: parts[0].trim().toIntOrNull() ?: 0
    val t = total ?: parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
    return when {
        n <= 0 && t <= 0 -> null
        t <= 0 -> "$n"
        else -> "${n.coerceAtLeast(0)}/$t"
    }
}

internal fun imageMime(bytes: ByteArray): String =
    if (bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
        bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
    ) "image/png" else "image/jpeg"

internal fun int32Le(value: Int): ByteArray =
    byteArrayOf(value.toByte(), (value shr 8).toByte(), (value shr 16).toByte(), (value shr 24).toByte())

internal fun int32Be(value: Int): ByteArray = int32Le(value).reversedArray()

internal fun readInt32Le(data: ByteArray, offset: Int): Int =
    (data[offset].toInt() and 0xFF) or
        ((data[offset + 1].toInt() and 0xFF) shl 8) or
        ((data[offset + 2].toInt() and 0xFF) shl 16) or
        ((data[offset + 3].toInt() and 0xFF) shl 24)

internal fun readInt32Be(data: ByteArray, offset: Int): Int = Integer.reverseBytes(readInt32Le(data, offset))

/** The Vorbis comment list shared by FLAC, Ogg Vorbis and Opus. [end] is the first byte after it in the source. */
internal class VorbisComments(
    private val vendor: String,
    val fields: LinkedHashMap<String, MutableList<String>>,
    val end: Int,
    private val lyricNames: Map<String, List<String>> = emptyMap(),
) {
    fun apply(edit: TagEdit) {
        set("TITLE", edit.title)
        set("ARTIST", edit.artist)
        set("ALBUM", edit.album)
        set("ALBUMARTIST", edit.albumArtist, "ALBUM ARTIST", "ALBUM_ARTIST")
        set("GENRE", edit.genre)
        set("DATE", edit.year, "YEAR")
        if (edit.comment != null) {
            userComment() // Don't collapse multiple comments into one.
            set("COMMENT", edit.comment)
        }
        setNumbering("TRACKNUMBER", "TRACKTOTAL", "TOTALTRACKS", edit.track, edit.trackTotal)
        setNumbering("DISCNUMBER", "DISCTOTAL", "TOTALDISCS", edit.disc, edit.discTotal)
        edit.lyrics?.let { lyrics ->
            val key = if (SYNCED_LINE.containsMatchIn(lyrics)) "SYNCEDLYRICS" else "LYRICS"
            if (!edit.replaceLyrics && key in fields) throw ExistingLyricsException()
            if (fields[key].orEmpty().size > 1) unsafeTags("This song has several matching lyrics")
            set(key, lyrics)
        }
    }

    fun userComment(): String {
        val values = fields["COMMENT"].orEmpty()
        if (values.size > 1) unsafeTags("This song has several comments")
        return values.singleOrNull().orEmpty()
    }

    private fun set(key: String, value: String?, vararg aliases: String) {
        if (value == null) return
        aliases.forEach(fields::remove)
        fields.remove(key)
        if (value.isNotBlank()) fields[key] = mutableListOf(value)
    }

    private fun setNumbering(key: String, totalKey: String, totalAlias: String, number: Int?, total: Int?) {
        if (number == null && total == null) return
        val current = fields[key]?.firstOrNull().orEmpty()
        val currentTotal = (fields[totalKey] ?: fields[totalAlias])?.firstOrNull()
        val merged = mergeNumbering(
            if ('/' in current || currentTotal == null) current else "$current/$currentTotal", number, total,
        )?.split('/')
        set(key, merged?.get(0)?.takeUnless { it == "0" }.orEmpty())
        set(totalKey, merged?.getOrNull(1).orEmpty(), totalAlias)
    }

    fun encode(): ByteArray {
        val entries = fields.flatMap { (key, values) ->
            values.mapIndexed { index, value -> "${lyricNames[key]?.getOrNull(index) ?: key}=$value" }
        }
        val out = ByteArrayOutputStream()
        fun write(text: String) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            out.write(int32Le(bytes.size))
            out.write(bytes)
        }
        write(vendor)
        out.write(int32Le(entries.size))
        entries.forEach(::write)
        return out.toByteArray()
    }

    companion object {
        private val SYNCED_LINE = Regex("""\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?]""")

        fun empty() = VorbisComments("Dazz It!", linkedMapOf(), 0)

        fun parse(data: ByteArray, start: Int): VorbisComments {
            var pos = start
            fun length(): Int {
                if (data.size - pos < 4) unsafeTags("Tags in this file are damaged")
                return readInt32Le(data, pos).also { pos += 4 }
            }
            fun text(): String {
                val size = length()
                if (size < 0 || size > data.size - pos) unsafeTags("Tags in this file are damaged")
                return decodeTagString(data, pos, size, Charsets.UTF_8).also { pos += size }
            }
            val vendor = text()
            val fields = linkedMapOf<String, MutableList<String>>()
            val lyricNames = mutableMapOf<String, MutableList<String>>()
            val count = length()
            if (count !in 0..65_536) unsafeTags("Tags in this file are damaged")
            repeat(count) {
                val entry = text()
                val split = entry.indexOf('=')
                if (split <= 0) unsafeTags("Tags in this file are damaged")
                val name = entry.substring(0, split)
                val key = name.uppercase()
                if ("LYRIC" in key) lyricNames.getOrPut(key) { mutableListOf() }.add(name)
                fields.getOrPut(key) { mutableListOf() }.add(entry.substring(split + 1))
            }
            return VorbisComments(vendor, fields, pos, lyricNames)
        }
    }
}

/** FLAC picture block, also used (base64) by Ogg Vorbis and Opus. */
internal fun encodePictureBlock(image: ByteArray): ByteArray {
    val mime = imageMime(image).toByteArray(Charsets.ISO_8859_1)
    val out = ByteArrayOutputStream(32 + mime.size + image.size)
    out.write(int32Be(FRONT_COVER))
    out.write(int32Be(mime.size))
    out.write(mime)
    out.write(int32Be(0)) // Description length
    out.write(int32Be(0)) // Width: unknown
    out.write(int32Be(0)) // Height: unknown
    out.write(int32Be(24)) // Colour depth
    out.write(int32Be(0)) // Palette size
    out.write(int32Be(image.size))
    out.write(image)
    return out.toByteArray()
}

/** True for a front cover or an untyped picture, which is what a new cover replaces. Back covers and booklets stay. */
internal fun isMainCover(pictureBlock: ByteArray): Boolean =
    pictureBlock.size < 4 || readInt32Be(pictureBlock, 0).let { it == FRONT_COVER || it == 0 }

private const val FRONT_COVER = 3
