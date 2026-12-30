package app.dazzit.player.ui.components

internal fun artworkFadeMillis(seconds: Int, playing: Boolean, keys: Boolean, focused: Boolean): Long? =
    if (seconds <= 0 || !playing || keys || focused) null else seconds * 1000L

internal fun artworkTapReveals(distance: Float, slop: Float, pointers: Int): Boolean =
    pointers == 1 && distance <= slop

internal fun artworkDragDismisses(downPx: Float, heightPx: Float): Boolean =
    heightPx > 0f && downPx > heightPx * 0.24f
