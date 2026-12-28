package app.dazzit.player.hardware

import android.content.Context
import android.media.MediaMetadataRetriever
import app.dazzit.player.core.TagField
import app.dazzit.player.ui.LibraryTrack

/** Missing COMMENT means unavailable. An absent comment on a readable file is the empty string. */
internal object TagReader {
    fun read(context: Context, track: LibraryTrack): Map<TagField, String> {
        val tags = linkedMapOf(
            TagField.TITLE to track.title,
            TagField.ARTIST to track.artist,
            TagField.ALBUM to track.album,
            TagField.ALBUM_ARTIST to track.albumArtist,
            TagField.GENRE to track.genres.joinToString("; "),
            TagField.YEAR to track.releaseDate,
        )
        val uri = track.uri ?: return tags
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            fun text(key: Int) = reader.extractMetadata(key)?.trim().orEmpty()
            fun put(field: TagField, value: String) {
                if (value.isNotEmpty()) tags[field] = value
            }
            put(TagField.TITLE, text(MediaMetadataRetriever.METADATA_KEY_TITLE))
            put(TagField.ARTIST, text(MediaMetadataRetriever.METADATA_KEY_ARTIST))
            put(TagField.ALBUM, text(MediaMetadataRetriever.METADATA_KEY_ALBUM))
            put(TagField.ALBUM_ARTIST, text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
            put(TagField.GENRE, text(MediaMetadataRetriever.METADATA_KEY_GENRE))
            put(TagField.YEAR, tagYear(text(MediaMetadataRetriever.METADATA_KEY_YEAR), text(MediaMetadataRetriever.METADATA_KEY_DATE)))
            numbering(text(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)).let { (number, total) ->
                put(TagField.TRACK, number)
                put(TagField.TRACK_TOTAL, total)
            }
            numbering(text(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)).let { (number, total) ->
                put(TagField.DISC, number)
                put(TagField.DISC_TOTAL, total)
            }
        } catch (_: Exception) {
            // An unreadable file still opens with what the library knows.
        } finally {
            runCatching { reader.release() }
        }
        val comment = try {
            context.contentResolver.openInputStream(uri)?.use(::readUserComment)
        } catch (_: Exception) {
            null
        }
        if (comment != null) tags[TagField.COMMENT] = comment
        return tags
    }
}

/** Splits "3/12" into its two halves. Zero means there is no number. */
internal fun numbering(raw: String): Pair<String, String> {
    fun half(at: Int) = raw.split('/').getOrNull(at)?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.toString().orEmpty()
    return half(0) to half(1)
}

/** Android gives a missing date as 1904, the start of its own clock. */
internal fun tagYear(year: String, date: String): String {
    val found = year.ifEmpty { date.take(4) }
    return found.takeIf { it.length >= 4 && it.take(4).all(Char::isDigit) && it.take(4) != "1904" && it.take(4) != "0000" }.orEmpty()
}
