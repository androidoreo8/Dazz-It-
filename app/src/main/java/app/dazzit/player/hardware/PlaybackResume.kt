package app.dazzit.player.hardware

/** A URI is neither necessary nor sufficient for a live paused request. */
internal fun canResumeRequest(
    expectedId: String,
    loadedId: String?,
    stopping: Boolean,
    nativeRoute: (() -> Int?)?,
): Boolean = loadedId == expectedId && !stopping && (nativeRoute == null || nativeRoute() != null)
