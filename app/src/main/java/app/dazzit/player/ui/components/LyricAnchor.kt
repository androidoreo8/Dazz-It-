package app.dazzit.player.ui.components

/** Lazy list offsets include leading padding. Preserve the style until a row would be cut off. */
internal fun lyricAnchor(start: Int, end: Int, row: Int, centered: Boolean, hidePast: Boolean): Int {
    val height = (end - start).coerceAtLeast(0)
    val preferred = when {
        hidePast -> 0
        centered -> start + (height - row) / 2
        else -> (height * 0.28f).toInt()
    }
    return preferred.coerceIn(start, (end - row).coerceAtLeast(start))
}
