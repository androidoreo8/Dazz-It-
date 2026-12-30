package app.dazzit.player.ui

import java.io.OutputStream

/** Publish only after encoding and closing the complete image successfully. */
internal fun writeRecapPng(
    open: () -> OutputStream?,
    encode: (OutputStream) -> Boolean,
    publish: () -> Boolean = { true },
    discard: () -> Unit,
): Boolean {
    val complete = runCatching { open()?.use(encode) == true && publish() }.getOrDefault(false)
    if (!complete) runCatching(discard)
    return complete
}
