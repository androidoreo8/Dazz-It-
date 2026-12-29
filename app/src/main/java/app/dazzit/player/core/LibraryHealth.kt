package app.dazzit.player.core

import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.TagEncodingRepair
import app.dazzit.player.ui.LibraryTrack

/** The lists a removed copy can be in. */
data class LibraryLists(
    val queue: List<LibraryTrack>,
    val upNext: List<LibraryTrack>,
    val playlists: List<CustomPlaylist>,
)

/** Removes extra copies. Playlists and Up Next keep the song by switching to the copy that stays. */
fun LibraryLists.withoutCopies(keepInstead: Map<String, String>): LibraryLists {
    val byId = queue.associateBy { it.id }
    return LibraryLists(
        queue = queue.filterNot { it.id in keepInstead },
        upNext = swapCopies(upNext, keepInstead, { it.id }) { byId[it] },
        playlists = playlists.map { it.copy(trackIds = swapCopies(it.trackIds, keepInstead, { id -> id }) { id -> id }) },
    )
}

private fun <T : Any> swapCopies(list: List<T>, keepInstead: Map<String, String>, id: (T) -> String, find: (String) -> T?): List<T> {
    if (list.none { id(it) in keepInstead }) return list
    val present = list.mapTo(mutableSetOf(), id)
    return list.mapNotNull { item ->
        val keep = keepInstead[id(item)] ?: return@mapNotNull item
        // The kept copy may already be in this list.
        if (present.add(keep)) find(keep) else null
    }
}

/** Undoes [withoutCopies]. Anything changed since then is left alone and only the missing copies return. */
fun LibraryLists.withCopiesBack(before: LibraryLists, after: LibraryLists, removed: Set<String>): LibraryLists {
    val oldPlaylists = before.playlists.associateBy { it.id }
    val cleanPlaylists = after.playlists.associateBy { it.id }
    return LibraryLists(
        queue = putBack(queue, before.queue, after.queue, removed) { it.id },
        upNext = putBack(upNext, before.upNext, after.upNext, removed) { it.id },
        playlists = playlists.map { now ->
            val old = oldPlaylists[now.id] ?: return@map now
            val clean = cleanPlaylists[now.id] ?: return@map now
            now.copy(trackIds = putBack(now.trackIds, old.trackIds, clean.trackIds, removed) { it })
        },
    )
}

private fun <T> putBack(now: List<T>, before: List<T>, after: List<T>, removed: Set<String>, id: (T) -> String): List<T> {
    if (now.map(id) == after.map(id)) {
        // Same songs in the same order. Keep the newer details of each one.
        val fresh = now.associateBy(id)
        return before.map { fresh[id(it)] ?: it }
    }
    val present = now.mapTo(mutableSetOf(), id)
    val result = now.toMutableList()
    before.forEachIndexed { index, item ->
        if (id(item) in removed && present.add(id(item))) result.add(index.coerceAtMost(result.size), item)
    }
    return result
}

/** What a file name says about a song: "03 - Artist - Title.flac" or "Title.flac". */
fun tagsFromFileName(fileName: String, knownArtist: String = ""): Map<TagField, String> {
    val stem = fileName.substringAfterLast('/').substringBeforeLast('.', fileName.substringAfterLast('/')).replace('_', ' ')
    // "99 Luftballons" is a title. "07 Title" and "7. Title" are not.
    val clean = stem.replace(Regex("""^\s*(\d{1,3}\s*[.)-]+\s*|0\d\s+)"""), "")
        .replace(Regex("""\s*\(\d+\)$"""), "").replace(Regex("""\s+"""), " ").trim()
    if (clean.none(Char::isLetterOrDigit)) return emptyMap()
    val parts = clean.split(Regex("""\s[-–—]\s""")).map { it.trim() }.filter { it.isNotEmpty() }
    return when {
        parts.size == 1 -> mapOf(TagField.TITLE to parts[0])
        parts.size != 2 -> emptyMap()
        knownArtist.isBlank() || parts[0].equals(knownArtist, true) ->
            mapOf(TagField.ARTIST to parts[0], TagField.TITLE to parts[1])
        else -> mapOf(TagField.TITLE to clean)
    }
}

/**
 * Tags in the file that are garbled or missing, with a better value where one is known.
 * An empty value means the tag is bad but there is nothing certain to replace it with.
 */
fun suggestTagFixes(inFile: Map<TagField, String>, fileName: String): Map<TagField, String> {
    val fixes = linkedMapOf<TagField, String>()
    for (field in listOf(TagField.TITLE, TagField.ARTIST, TagField.ALBUM, TagField.ALBUM_ARTIST)) {
        val value = inFile[field].orEmpty()
        val (repaired, wasGarbled) = TagEncodingRepair.tryRepairField(value)
        if (wasGarbled) fixes[field] = repaired
        else if ('\uFFFD' in value) fixes[field] = ""
    }
    val artist = fixes[TagField.ARTIST] ?: inFile[TagField.ARTIST].orEmpty()
    val noArtist = MetadataAndArtResolver.isPlaceholderArtist(artist) && !artist.equals("various", true)
    val noTitle = MetadataAndArtResolver.isPlaceholderTitle(fixes[TagField.TITLE] ?: inFile[TagField.TITLE])
    if (noArtist || noTitle) {
        val named = tagsFromFileName(fileName, artist.takeUnless { noArtist }.orEmpty())
        if (noTitle) {
            fixes[TagField.TITLE] = named[TagField.TITLE].orEmpty()
                .takeUnless { MetadataAndArtResolver.isPlaceholderTitle(it) }.orEmpty()
        }
        if (noArtist) fixes[TagField.ARTIST] = named[TagField.ARTIST].orEmpty()
    }
    return fixes
}
