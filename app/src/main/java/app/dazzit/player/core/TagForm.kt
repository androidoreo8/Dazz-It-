package app.dazzit.player.core

import app.dazzit.player.hardware.TagEdit

/** The fields people can edit, in the order they are shown. */
enum class TagField(val label: String, val number: Boolean = false, val perSong: Boolean = false) {
    TITLE("Title", perSong = true),
    ARTIST("Artist"),
    ALBUM("Album"),
    ALBUM_ARTIST("Album artist"),
    GENRE("Genre"),
    YEAR("Year"),
    TRACK("Track", number = true, perSong = true),
    TRACK_TOTAL("of", number = true),
    DISC("Disc", number = true),
    DISC_TOTAL("of", number = true),
    COMMENT("Comment"),
}

/** What a group of songs has in one field. [mixed] means they differ, so there is no single value to show. */
data class SharedTag(val value: String = "", val mixed: Boolean = false)

fun sharedTags(songs: List<Map<TagField, String>>): Map<TagField, SharedTag> = TagField.entries.associateWith { field ->
    val values = songs.map { it[field].orEmpty().trim() }.distinct()
    if (values.size > 1) SharedTag(mixed = true) else SharedTag(values.firstOrNull().orEmpty())
}

/** Only what the person really changed. A mixed field left empty stays as it is in every song. */
fun changedTags(original: Map<TagField, SharedTag>, typed: Map<TagField, String>): Map<TagField, String> =
    typed.mapValues { it.value.trim() }.filter { (field, value) ->
        val before = original[field] ?: SharedTag()
        when {
            value == before.value && !before.mixed -> false
            value.isNotEmpty() -> true
            before.mixed -> false
            // A song always keeps a name, a performer and an album.
            else -> field != TagField.TITLE && field != TagField.ARTIST && field != TagField.ALBUM
        }
    }

fun tagEditOf(changes: Map<TagField, String>, cover: ByteArray? = null): TagEdit {
    fun number(field: TagField) = changes[field]?.let { it.toIntOrNull() ?: 0 }
    return TagEdit(
        title = changes[TagField.TITLE],
        artist = changes[TagField.ARTIST],
        album = changes[TagField.ALBUM],
        albumArtist = changes[TagField.ALBUM_ARTIST],
        genre = changes[TagField.GENRE],
        year = changes[TagField.YEAR],
        track = number(TagField.TRACK),
        trackTotal = number(TagField.TRACK_TOTAL),
        disc = number(TagField.DISC),
        discTotal = number(TagField.DISC_TOTAL),
        comment = changes[TagField.COMMENT],
        cover = cover,
    )
}

/** What people may type in a field. */
fun cleanTagInput(field: TagField, text: String): String = when {
    field.number -> text.filter(Char::isDigit).take(4)
    field == TagField.YEAR -> text.filter { it.isDigit() || it == '-' }.take(10)
    else -> text.take(4_000)
}

enum class FileNaming(val label: String) {
    KEEP("Keep"),
    TITLE("Title"),
    TRACK_TITLE("01 Title"),
    ARTIST_TITLE("Artist - Title"),
}

/** A safe file name built from the tags, or null when there is no title to use. */
fun fileNameFor(naming: FileNaming, tags: Map<TagField, String>, currentName: String): String? {
    val title = tags[TagField.TITLE].orEmpty().trim()
    if (naming == FileNaming.KEEP || title.isEmpty()) return null
    val artist = tags[TagField.ARTIST].orEmpty().trim()
    val track = tags[TagField.TRACK]?.toIntOrNull() ?: 0
    val stem = when (naming) {
        FileNaming.TRACK_TITLE -> if (track > 0) "${track.toString().padStart(2, '0')} $title" else title
        FileNaming.ARTIST_TITLE -> if (artist.isNotEmpty()) "$artist - $title" else title
        else -> title
    }
    val safe = stem.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("")
        .replace(Regex("\\s+"), " ").trim(' ', '.').takeBytes(200)
    val extension = currentName.substringAfterLast('.', "")
    if (safe.isEmpty() || extension.isEmpty()) return null
    return "$safe.$extension".takeUnless { it == currentName }
}

/** Phones limit a file name by its size in bytes, and one Japanese letter takes three. */
private fun String.takeBytes(limit: Int): String {
    var used = 0
    val out = StringBuilder()
    codePoints().forEach { point ->
        val piece = String(Character.toChars(point))
        used += piece.toByteArray(Charsets.UTF_8).size
        if (used <= limit) out.append(piece)
    }
    return out.toString().trimEnd()
}
