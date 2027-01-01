package app.dazzit.player.ui.screens

import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibrarySourceFilter
import app.dazzit.player.stream.isCatalogOnlyTrackId
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import kotlin.math.roundToInt

internal enum class DrawTint { Gold, Violet, Blue, Accent }

internal data class DrawTier(val line: String, val tint: DrawTint)

/** Describe the actual pool after filtering and excluding previous draws. Likes take precedence. */
internal fun drawTier(
    pick: LibraryTrack,
    pool: List<LibraryTrack>,
    plays: Map<String, Int>,
    liked: Set<String>,
): DrawTier {
    fun group(id: String): String {
        val count = plays[id] ?: 0
        return when {
            id in liked -> "Liked"
            count >= 10 -> "Heavy rotation"
            count >= 3 -> "Regular"
            count >= 1 -> "Deep cut"
            else -> "Not played yet"
        }
    }
    val label = group(pick.id)
    val matches = pool.count { group(it.id) == label }
    val share = matches.toDouble() / pool.size
    val tint = when {
        share <= 0.02 -> DrawTint.Gold
        share <= 0.10 -> DrawTint.Violet
        share <= 0.35 -> DrawTint.Blue
        else -> DrawTint.Accent
    }
    val odds = (pool.size.toDouble() / matches).roundToInt()
    val line = when {
        matches == pool.size -> label
        odds == 1 -> "$label · $matches in ${pool.size}" // Never imply certainty by rounding to 1 in 1.
        else -> "$label · 1 in $odds"
    }
    return DrawTier(line, tint)
}

internal fun visibleLibrarySource(mode: HomeFeedMode, saved: LibrarySourceFilter): LibrarySourceFilter =
    if (mode == HomeFeedMode.LOCAL) LibrarySourceFilter.LOCAL else saved

/** Draw keeps only songs on this device, so every view that can show them may open it. */
internal fun allowsLocalDraw(source: LibrarySourceFilter): Boolean =
    source == LibrarySourceFilter.LOCAL || source == LibrarySourceFilter.ALL

private fun LibraryTrack.isDeviceSource(): Boolean =
    !id.startsWith("byos:") && !id.startsWith("yt:") && hasLocalDrawSource()

internal fun drawChoices(
    catalog: List<LibraryTrack>,
    saved: Set<String>?,
    liked: Set<String>?,
): List<LibraryTrack> = catalog.filter {
    it.isDeviceSource() &&
        (liked == null || it.id in liked) &&
        (saved == null || it.drawKey() in saved)
}

/** Resolve only indexed files in the current view. A playlist entry alone cannot grant access. */
internal fun localDrawCatalog(
    library: List<LibraryTrack>,
    visible: Sequence<LibraryTrack>,
    unavailable: Set<String>,
    activeId: String? = null,
    queued: List<LibraryTrack> = emptyList(),
    filtered: List<LibraryTrack> = library,
    seen: Set<String> = emptySet(),
): List<LibraryTrack> {
    val unique = HashMap<String, LibraryTrack?>()
    for (track in library) {
        // Conflicting IDs must not silently substitute one file for another.
        unique[track.id] = if (track.id in unique && unique[track.id] != track) null else track
    }
    val inQueue = queued.mapTo(HashSet()) { it.id }
    val allowed = if (filtered === library) null else filtered.mapTo(HashSet()) { it.id }
    return visible.mapNotNull { row ->
        unique[row.id]?.takeIf { it.uri == row.uri && row.videoId == null }
    }.filter { track ->
        track.id.isNotBlank() && track.id !in unavailable && track.id !in seen &&
            track.id != activeId && track.id !in inQueue && (allowed == null || track.id in allowed) &&
            track.videoId == null && !track.id.startsWith("sp_") && !isCatalogOnlyTrackId(track.id) &&
            !track.isReferenceTone && !track.streamUnavailable && track.canPlayOffline() && track.isDeviceSource()
    }.distinctBy { it.id }.toList()
}

/** A fresh index or queue can arrive between preview and the next Compose frame. */
internal fun canAcceptDraw(
    pick: LibraryTrack,
    library: List<LibraryTrack>,
    activeId: String?,
    queued: List<LibraryTrack>,
    unavailable: Set<String>,
): Boolean {
    if (pick.id == activeId || pick.id in unavailable || queued.any { it.id == pick.id }) return false
    var found = false
    for (entry in library) {
        if (entry.id != pick.id) continue
        if (entry != pick) return false
        found = true
    }
    return found
}
