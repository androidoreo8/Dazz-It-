package app.dazzit.player.ui.screens

import app.dazzit.player.ui.LibraryTrack
import kotlin.random.Random
import uniffi.dazzit_core.revealDrawSong
import uniffi.dazzit_core.revealPersonalSong

/** Draw owns a native preview until exactly one terminal call, even if a batch fails partway. */
internal class DrawHandle(
    val id: UInt,
    private val accept: (UInt) -> UInt?,
    private val cancel: () -> Unit,
    private val close: () -> Unit,
) {
    private var pending = true

    fun finish(keep: Boolean): Boolean {
        if (!pending) return false
        pending = false
        return try {
            if (keep) accept(id) == id else {
                cancel()
                false
            }
        } finally {
            close()
        }
    }
}

private fun preview(
    pool: List<LibraryTrack>, ids: List<UInt>, onlineFirst: Boolean, slot: Int,
): DrawHandle? {
    val native = if (pool.none { it.videoId != null }) {
        revealPersonalSong(ids, Random.nextInt(ids.size).toUInt())
    } else {
        val origins = ByteArray(pool.size) { if (pool[it].videoId == null) 0 else 1 }
        revealDrawSong(origins, onlineFirst, slot.toUInt(), Random.nextInt().toUInt())
    } ?: return null
    var owned = true
    try {
        val id = native.handle() ?: return null
        val track = pool.getOrNull(id.toInt() - 1) ?: return null
        val accept: (UInt) -> UInt? = if (track.videoId == null) native::accept else native::acceptOnline
        return DrawHandle(id, accept, native::cancel, native::close).also { owned = false }
    } finally {
        if (owned) try { native.cancel() } finally { native.close() }
    }
}

internal data class DrawPick(
    val track: LibraryTrack,
    val queued: Boolean,
    val tier: DrawTier,
    val handle: DrawHandle,
)

internal fun firstLight(tier: DrawTint, upgrade: Boolean): DrawTint =
    if (upgrade) DrawTint.entries.getOrNull(tier.ordinal + 1) ?: tier else tier

/** Each native list indexes its own remaining pool. The same pool determines the exact group share. */
internal fun drawBatch(
    eligible: List<LibraryTrack>,
    queued: Set<String>,
    count: Int,
    plays: Map<String, Int>,
    liked: Set<String>,
    reveal: ((List<UInt>, Int) -> DrawHandle?)? = null,
): List<DrawPick> = drawBatchWithTaste(eligible, queued, count, plays, liked, null, reveal)

internal fun drawBatchWithTaste(
    eligible: List<LibraryTrack>, queued: Set<String>, count: Int, plays: Map<String, Int>,
    liked: Set<String>, artists: Set<String>?, reveal: ((List<UInt>, Int) -> DrawHandle?)? = null,
): List<DrawPick> {
    val (waiting, fresh) = eligible.distinctBy { it.id }.partition { it.id in queued }
    val picks = ArrayList<DrawPick>(10)
    val onlineFirst = Random.nextBoolean()
    var complete = false
    try {
        for (group in listOf(fresh, waiting)) {
            val pool = group.toMutableList()
            val ids = MutableList(pool.size) { (it + 1).toUInt() }
            while (pool.isNotEmpty() && picks.size < count.coerceAtMost(10)) {
                val handle = if (reveal == null) preview(pool, ids, onlineFirst, picks.size)
                    else reveal(ids, Random.nextInt(ids.size))
                if (handle == null) return emptyList()
                var added = false
                try {
                    val index = handle.id.toInt() - 1
                    val track = pool.getOrNull(index) ?: return emptyList()
                    val tier = if (artists == null) drawTier(track, pool, plays, liked)
                        else discoveryTier(track, plays[track.id] ?: 0, track.id in liked, artists)
                    picks.add(DrawPick(track, group === waiting, tier, handle))
                    added = true
                    pool[index] = pool.last()
                    pool.removeAt(pool.lastIndex)
                    ids.removeAt(ids.lastIndex)
                } finally {
                    if (!added) handle.finish(false)
                }
            }
            if (picks.size == count) break
        }
        complete = true
        return picks
    } finally {
        if (!complete) picks.forEach { it.handle.finish(false) }
    }
}
