package app.dazzit.player.hardware

/** Android already applies STREAM_MUSIC to managed tracks on variable-volume devices. */
internal fun playbackGain(level: Float, duck: Float, appliesSystemVolume: Boolean): Float =
    if (appliesSystemVolume) duck else level * duck

internal fun mediaVolumeStep(level: Float, maximum: Int): Int =
    (level.coerceIn(0f, 1f) * maximum + 0.5f).toInt().coerceIn(0, maximum)
